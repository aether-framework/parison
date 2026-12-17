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
 * Tests of comments in the map view against the SDK's fake host: the tool by role, marking by keys, posting with the
 * region and the view, the right button that still moves the map, others' comments live, and the panel's actions.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "../view/context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../view/fixture.test-support.ts";
import { MapView } from "../view/MapView.tsx";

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
 * Renders the map view over the fixture.
 *
 * @param host - the host, with the person's role
 * @param reopen - a map of the host to open again, as a reload does, or `undefined` for a new one
 * @returns the rendered view
 */
async function renderMap(host: FakeHost, reopen?: string): Promise<Awaited<ReturnType<typeof renderView>>> {
  const view = await renderView(TestedMap, { documentType: MAP, content: MAP_CONTENT, parted: true, module: definition, host, ...(reopen === undefined ? {} : { reopen }) });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  return view;
}

/**
 * Makes a host with the fixture's tileset image.
 *
 * @param role - the person's role
 * @returns the host
 */
function hostAs(role: "VIEWER" | "COMMENTER" | "EDITOR"): FakeHost {
  return createFakeHost({ role, assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
}

/**
 * Returns what the comment live region says.
 *
 * @param view - the rendered view
 * @returns the text
 */
function commentSaid(view: Awaited<ReturnType<typeof renderView>>): string {
  return view.container.ownerDocument.querySelector("[data-comment-announcement]")?.textContent ?? "";
}


/**
 * Rests the pointer on the map and reads the cell the status bar names under it.
 *
 * @param view - the rendered view
 * @param map - the map
 * @param x - where across, in CSS pixels
 * @param y - where down
 * @returns the status bar's words for the cell
 */
async function cellUnder(view: Awaited<ReturnType<typeof renderView>>, map: HTMLElement, x: number, y: number): Promise<string> {
  fireEvent.pointerMove(map, { pointerId: 9, clientX: x, clientY: y });
  let text = "";
  // The status bar names the keyboard cursor's cell until the hover lands a frame later; only the pointer's counts.
  await waitFor(() => {
    const cell = view.container.ownerDocument.querySelector("[data-cell]");
    expect(cell?.parentElement?.getAttribute("title")).toBe("Cell under the pointer");
    text = cell?.textContent ?? "";
    expect(text).not.toBe("");
  });
  return text;
}

/**
 * Walks the keyboard cursor to a cell, from the middle row where it starts.
 *
 * @param map - the map
 * @param x - the column
 * @param y - the row, at most 20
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
 * Makes the anchor of a region.
 *
 * @param data - the region
 * @returns the anchor
 */
function region(data: Record<string, unknown>): { readonly $payload: string; readonly version: number; readonly data: Record<string, unknown> } {
  return { $payload: "core.map:comment-region", version: 1, data };
}

/** Aiko, who comments in the tests. */
const AIKO = { username: "aiko", displayName: "Aiko" };

describe("comments on the map", () => {
  afterEach(cleanup);

  test("a commenter marks cells by keys and posts a comment with its region, layer and view", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    const map = view.getByRole("application");
    expect(view.getByRole("button", { name: "Comment (M)" })).toBeTruthy();
    expect(view.queryByRole("button", { name: /Stamp/ })).toBeNull();

    fireEvent.keyDown(map, { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowDown" });
    fireEvent.keyDown(map, { key: "Enter", shiftKey: true });
    expect(within(bar).getByText("1 mark")).toBeTruthy();

    // The right button moves the map with the comment tool too: it draws nothing, and the cell under a resting
    // pointer is another one afterwards.
    const before = await cellUnder(view, map, 100, 100);
    fireEvent.pointerDown(map, { button: 2, pointerId: 7, clientX: 40, clientY: 40 });
    fireEvent.pointerMove(map, { pointerId: 7, clientX: 90, clientY: 90 });
    fireEvent.pointerUp(map, { button: 2, pointerId: 7, clientX: 90, clientY: 90 });
    expect(within(bar).getByText("1 mark")).toBeTruthy();
    fireEvent.pointerMove(map, { pointerId: 9, clientX: 100, clientY: 100 });
    await waitFor(() => expect(view.container.ownerDocument.querySelector("[data-cell]")?.textContent).not.toBe(before));

    await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
    const composer = await view.findByRole("form", { name: "New comment" });
    await view.user.click(within(composer).getByRole("checkbox", { name: "Attach a picture of the view" }));
    await view.user.type(within(composer).getByRole("textbox", { name: "What should change here?" }), "Gras fehlt hier.");
    await view.user.click(within(composer).getByRole("button", { name: "Post comment" }));

    await waitFor(() => expect(host.comments.threads(view.documentId)).toHaveLength(1));
    const thread = host.comments.threads(view.documentId)[0];
    const anchor = thread?.anchor;
    expect(anchor?.$payload).toBe("core.map:comment-region");
    const data = anchor?.data as { marks: unknown[]; bounds: unknown; view: { zoom: number; layers: string[] } };
    expect(data.marks).toHaveLength(1);
    expect((data.marks[0] as { kind: string; width: number; height: number }).width).toBe(2);
    expect(data.bounds).toEqual(data.marks[0] === undefined ? undefined : { x: (data.marks[0] as { x: number }).x, y: (data.marks[0] as { y: number }).y, width: 2, height: 2 });
    expect(data.view.zoom).toBeGreaterThan(0);
    expect(data.view.layers.length).toBeGreaterThan(0);
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    expect(await within(panel).findByText("Gras fehlt hier.")).toBeTruthy();
  });

  test("a viewer reads comments without the tool, hears new ones, and shows them as they were", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    expect(view.queryByRole("button", { name: "Comment (M)" })).toBeNull();
    fireEvent.keyDown(view.getByRole("application"), { key: "m" });
    expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull();

    host.comments.post(view.documentId, { username: "aiko", displayName: "Aiko" }, {
      body: "Der Baum steht auf der Grenze.",
      anchor: {
        $payload: "core.map:comment-region",
        version: 1,
        data: { marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }], view: { x: 24, y: 24, zoom: 2, variants: {}, layers: [] } },
      },
    });
    await waitFor(() => expect(commentSaid(view)).toBe("Aiko commented: Der Baum steht auf der Grenze."));
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const item = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
    // The item leads with its marks counted; their places are in the tooltip.
    expect(within(item).getByText("1 box")).toBeTruthy();
    expect(within(item).getByTitle("2 by 2 cells from 1, 1")).toBeTruthy();
    expect(within(item).queryByRole("button", { name: "Resolve" })).toBeNull();
    await view.user.click(within(item).getByRole("button", { name: "Show as it was" }));
    expect(item.getAttribute("aria-current")).toBe("true");
  });

  test("an editor replies to and resolves a thread, which moves to the resolved ones", async () => {
    const host = hostAs("EDITOR");
    const view = await renderMap(host);
    host.comments.post(view.documentId, { username: "aiko", displayName: "Aiko" }, { body: "About the whole map." });
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const item = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
    expect(within(item).getByText("About the whole map")).toBeTruthy();
    await view.user.click(within(item).getByRole("button", { name: "Reply" }));
    await view.user.type(within(item).getByRole("textbox", { name: "Reply to Aiko" }), "Done.");
    await view.user.click(within(item).getByRole("button", { name: "Send reply" }));
    await waitFor(() => expect(host.comments.threads(view.documentId)[0]?.comments).toHaveLength(2));
    await view.user.click(within(item).getByRole("button", { name: "Resolve" }));
    await waitFor(() => expect(within(panel).getByText("Resolved (1)")).toBeTruthy());
    expect(within(panel).getByText("No open comments. Choose the comment tool (M), mark the map and write what should change.")).toBeTruthy();
  });
  test("Enter on a cell a comment covers opens that comment in the panel and moves the focus there", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    host.comments.post(view.documentId, AIKO, { body: "Whole map.", anchor: region({ marks: [{ kind: "rect", x: 0, y: 0, width: 40, height: 40 }], layer: "ground" }) });
    const map = view.getByRole("application");
    await waitFor(() => expect(commentSaid(view)).toContain("Aiko commented"));
    walkTo(map, 3, 14);
    fireEvent.keyDown(map, { key: "Enter" });

    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const item = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
    await waitFor(() => expect(view.container.ownerDocument.activeElement).toBe(item));
    expect(item.getAttribute("aria-current")).toBe("true");
    // The item leads with the layer's name, not with coordinates.
    expect(within(item).getByText("Ground · 1 box")).toBeTruthy();

    // The comment is open now, so a second Enter on the same cell inspects the cell.
    map.focus();
    fireEvent.keyDown(map, { key: "Enter" });
    await waitFor(() => expect(view.getByRole("tab", { name: "Inspector" }).getAttribute("aria-selected")).toBe("true"));
  });

  test("a posted comment is brought into view and focused", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
    const composer = await view.findByRole("form", { name: "New comment" });
    await view.user.click(within(composer).getByRole("checkbox", { name: "Attach a picture of the view" }));
    await view.user.type(within(composer).getByRole("textbox", { name: "What should change here?" }), "Mine.");
    await view.user.click(within(composer).getByRole("button", { name: "Post comment" }));

    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const item = await within(panel).findByRole("listitem", { name: "Comment by Mira" });
    await waitFor(() => expect(view.container.ownerDocument.activeElement).toBe(item));
  });

  test("a pinch with the comment tool zooms and draws nothing", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    fireEvent.pointerDown(map, { button: 0, pointerId: 1, clientX: 100, clientY: 100 });
    fireEvent.pointerDown(map, { button: 0, pointerId: 2, clientX: 140, clientY: 100 });
    fireEvent.pointerMove(map, { pointerId: 2, clientX: 200, clientY: 100 });
    fireEvent.pointerUp(map, { button: 0, pointerId: 2, clientX: 200, clientY: 100 });
    fireEvent.pointerUp(map, { button: 0, pointerId: 1, clientX: 100, clientY: 100 });
    expect(within(bar).getByText("Nothing marked yet")).toBeTruthy();
  });

  test("show as it was leaves layers alone that it cannot know, and says what it could not bring back", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    host.comments.post(view.documentId, AIKO, {
      body: "Autumn leaves.",
      anchor: region({ marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }], view: { x: 24, y: 24, zoom: 2, variants: { season: "autumn" }, layers: ["ground", "terrain", "walk", "places"] } }),
    });
    host.comments.post(view.documentId, AIKO, {
      body: "Old layers.",
      anchor: region({ marks: [{ kind: "rect", x: 3, y: 3, width: 2, height: 2 }], view: { x: 24, y: 24, zoom: 2, variants: {}, layers: ["gone-1", "gone-2"] } }),
    });
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const autumn = (await within(panel).findAllByRole("listitem", { name: "Comment by Aiko" }))[0];
    if (autumn === undefined) {
      throw new Error("no thread");
    }
    expect(within(autumn).getByText(/Season autumn/)).toBeTruthy();
    await view.user.click(within(autumn).getByRole("button", { name: "Show as it was" }));
    await waitFor(() => expect(within(autumn).getByText(/autumn isn.t on this map/)).toBeTruthy());
    expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("summer");

    const old = (await within(panel).findAllByRole("listitem", { name: "Comment by Aiko" }))[1];
    if (old === undefined) {
      throw new Error("no thread");
    }
    await view.user.click(within(old).getByRole("button", { name: "Show as it was" }));
    await waitFor(() => expect(within(old).getByText(/layers .* aren.t on this map/i)).toBeTruthy());
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    expect(view.getByRole("button", { name: "Ground visible" }).getAttribute("aria-pressed")).toBe("true");
    expect(view.queryByRole("button", { name: "Back to the map's settings" })).toBeNull();
  });

  test("a refused resolve is said at the thread", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    host.comments.failNext("The module is turned off");
    host.comments.post(view.documentId, AIKO, { body: "Fix it." });
    const item = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
    await view.user.click(within(item).getByRole("button", { name: "Resolve" }));
    expect(await within(item).findByRole("alert")).toBeTruthy();
    expect(within(item).getByRole("alert").textContent).toContain("The module is turned off");
  });

  test("the kinds of mark move with the arrow keys, as one stop of the Tab key", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    fireEvent.keyDown(view.getByRole("application"), { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    const kinds = within(bar).getByRole("radiogroup");
    const box = within(kinds).getByRole("radio", { name: "Box" });
    expect(within(kinds).getAllByRole("radio").filter((radio) => radio.tabIndex === 0)).toEqual([box]);
    box.focus();
    fireEvent.keyDown(box, { key: "ArrowRight" });
    const cells = within(kinds).getByRole("radio", { name: "Cells" });
    expect(cells.getAttribute("aria-checked")).toBe("true");
    expect(view.container.ownerDocument.activeElement).toBe(cells);
  });

  test("the search narrows the list to comments that mention the words", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    host.comments.post(view.documentId, AIKO, { body: "The bridge is short." });
    host.comments.post(view.documentId, AIKO, { body: "Grass is missing." });
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    await waitFor(() => expect(within(panel).getAllByRole("listitem", { name: "Comment by Aiko" })).toHaveLength(2));
    await view.user.type(within(panel).getByRole("searchbox", { name: "Search comments" }), "bridge");
    await waitFor(() => expect(within(panel).getAllByRole("listitem", { name: "Comment by Aiko" })).toHaveLength(1));
    expect(within(panel).getByText("The bridge is short.")).toBeTruthy();
  });
  test("back to your view returns to the person's own view after several comments were shown as they were", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    for (const [body, season] of [["In winter.", "winter"], ["In summer.", "summer"]] as const) {
      host.comments.post(view.documentId, AIKO, { body, anchor: region({ marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }], view: { x: 24, y: 24, zoom: 2, variants: { season }, layers: [] } }) });
    }
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    await waitFor(() => expect(within(panel).getAllByRole("listitem", { name: "Comment by Aiko" })).toHaveLength(2));
    const [winter, summer] = within(panel).getAllByRole("listitem", { name: "Comment by Aiko" });
    if (winter === undefined || summer === undefined) {
      throw new Error("no threads");
    }
    await view.user.click(within(winter).getByRole("button", { name: "Show as it was" }));
    await waitFor(() => expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("winter"));
    await view.user.click(within(summer).getByRole("button", { name: "Show as it was" }));
    await waitFor(() => expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("summer"));
    await view.user.click(within(summer).getByRole("button", { name: "Back to your view" }));

    await waitFor(() => expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("summer"));
    expect(view.getByRole("combobox", { name: "Season" }).textContent).not.toContain("winter");
  });

  test("show as it was overrides the view the person keeps only for a while, and back and a reload bring it back", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await view.user.click(view.getByRole("button", { name: "Hide markers" }));
    await host.clock.advance(1000);
    const kept = host.preferences("document", "core.map", view.documentId).view;
    expect(kept).toEqual({ visible: { places: false }, opacity: {}, variants: {}, comments: true, suggestions: true, solo: null, markers: ["places"] });
    host.comments.post(view.documentId, AIKO, {
      body: "In winter, with the places.",
      anchor: region({ marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }], view: { x: 24, y: 24, zoom: 2, variants: { season: "winter" }, layers: ["terrain", "ground", "snow", "places"] } }),
    });
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const thread = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
    await view.user.click(within(thread).getByRole("button", { name: "Show as it was" }));
    await waitFor(() => expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("winter"));
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", view.documentId).view).toEqual(kept);

    await view.user.click(within(thread).getByRole("button", { name: "Back to your view" }));
    await waitFor(() => expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("summer"));
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    expect(view.getByRole("button", { name: "Show markers" }).getAttribute("aria-pressed")).toBe("true");
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", view.documentId).view).toEqual(kept);
    view.unmount();

    const again = await renderMap(host, view.documentId);
    await again.user.click(again.getByRole("tab", { name: "Layers" }));
    await waitFor(() => expect(again.getByRole("button", { name: "Show markers" }).getAttribute("aria-pressed")).toBe("true"));
  });

  test("a change after show as it was is kept on the person's own view, and the comment's view never is", async () => {
    const host = hostAs("VIEWER");
    const view = await renderMap(host);
    host.comments.post(view.documentId, AIKO, {
      body: "In winter, without the places.",
      anchor: region({ marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }], view: { x: 24, y: 24, zoom: 2, variants: { season: "winter" }, layers: ["terrain", "ground", "snow", "walk"] } }),
    });
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    const thread = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
    await view.user.click(within(thread).getByRole("button", { name: "Show as it was" }));
    await waitFor(() => expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("winter"));
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", view.documentId).view).toBeUndefined();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await view.user.click(view.getByRole("button", { name: "2 more layers of objects or data" }));
    await view.user.click(view.getByRole("button", { name: "Walkable visible" }));
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", view.documentId).view).toEqual({ visible: { walk: false }, opacity: {}, variants: {}, comments: true, suggestions: true, solo: null, markers: null });
    view.unmount();

    const again = await renderMap(host, view.documentId);
    await again.user.click(again.getByRole("tab", { name: "Layers" }));
    await again.user.click(again.getByRole("button", { name: "2 more layers of objects or data" }));
    await waitFor(() => expect(again.getByRole("button", { name: "Walkable visible" }).getAttribute("aria-pressed")).toBe("false"));
    expect(again.getByRole("button", { name: "Places visible" }).getAttribute("aria-pressed")).toBe("true");
    expect(again.getByRole("combobox", { name: "Season" }).textContent).toContain("summer");
  });
});

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView>>;

/**
 * Plays a commenter's whole way in: the comment tool by M, a mark by Enter, the composer, the text, the post. The
 * posted comment is then the one looked at, with the map stepped back behind it.
 *
 * @param host - the host
 * @returns the view, the map and the posted comment's item in the panel
 */
async function postedComment(host: FakeHost): Promise<{ readonly view: View; readonly map: HTMLElement; readonly item: HTMLElement }> {
  const view = await renderMap(host);
  const map = view.getByRole("application");
  fireEvent.keyDown(map, { key: "m" });
  const bar = await view.findByRole("toolbar", { name: "Comment marks" });
  fireEvent.keyDown(map, { key: "Enter" });
  await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
  const composer = await view.findByRole("form", { name: "New comment" });
  await view.user.click(within(composer).getByRole("checkbox", { name: "Attach a picture of the view" }));
  await view.user.type(within(composer).getByRole("textbox", { name: "What should change here?" }), "Wall is wrong.");
  await view.user.click(within(composer).getByRole("button", { name: "Post comment" }));
  const panel = await view.findByRole("region", { name: "Comments on this map" });
  const item = await within(panel).findByRole("listitem", { name: "Comment by Mira" });
  await waitFor(() => expect(item.getAttribute("aria-current")).toBe("true"));
  expect(map.hasAttribute("data-veiled")).toBe(true);
  return { view, map, item };
}

/**
 * Asserts that no comment is looked at any more and the map is not stepped back behind one.
 *
 * @param map - the map
 * @param item - the comment's item in the panel, while it is shown
 */
async function expectWholeMap(map: HTMLElement, item: HTMLElement | null): Promise<void> {
  await waitFor(() => expect(map.hasAttribute("data-veiled")).toBe(false));
  if (item !== null && item.isConnected) {
    expect(item.getAttribute("aria-current")).toBeNull();
  }
}

/**
 * Returns the words of the status bar's gesture line.
 *
 * @param view - the view
 * @returns the words
 */
function gestureLine(view: View): string {
  return view.container.ownerDocument.querySelector("[aria-label='What the pointer does']")?.textContent ?? "";
}

describe("every way out of comments ends the comment tool and the veil", () => {
  afterEach(cleanup);

  test("after posting, Escape from the panel ends the veil, and a second Escape leaves the comment tool", async () => {
    const { view, map, item } = await postedComment(hostAs("COMMENTER"));
    expect(gestureLine(view)).toContain("Escshow the whole map again");
    // The focus is on the posted comment in the panel, where the person's Escape lands.
    await waitFor(() => expect(view.container.ownerDocument.activeElement).toBe(item));
    fireEvent.keyDown(item, { key: "Escape" });
    await expectWholeMap(map, item);
    expect(gestureLine(view)).not.toContain("show the whole map again");
    fireEvent.keyDown(map, { key: "Escape" });
    await waitFor(() => expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull());
    expect(view.getByRole("button", { name: "Inspect (V)" }).getAttribute("aria-pressed")).toBe("true");
  });

  test("after posting, Escape pressed on the map ends the veil and the comment tool step by step", async () => {
    const { view, map, item } = await postedComment(hostAs("COMMENTER"));
    map.focus();
    fireEvent.keyDown(map, { key: "Escape" });
    await expectWholeMap(map, item);
    fireEvent.keyDown(map, { key: "Escape" });
    await waitFor(() => expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull());
    // More Escapes change nothing and bring nothing back.
    fireEvent.keyDown(map, { key: "Escape" });
    fireEvent.keyDown(map, { key: "Escape" });
    await expectWholeMap(map, item);
  });

  test("after posting, another tool on the rail ends the veil and the comment tool at once", async () => {
    const { view, map, item } = await postedComment(hostAs("COMMENTER"));
    await view.user.click(view.getByRole("button", { name: "Inspect (V)" }));
    await expectWholeMap(map, item);
    expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull();
  });

  test("after posting, M again ends the veil and the comment tool at once", async () => {
    const { view, map, item } = await postedComment(hostAs("COMMENTER"));
    map.focus();
    fireEvent.keyDown(map, { key: "m" });
    await expectWholeMap(map, item);
    await waitFor(() => expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull());
  });

  test("after posting, the comment bar's Done leaves the tool and ends the veil", async () => {
    const { view, map, item } = await postedComment(hostAs("COMMENTER"));
    const bar = view.getByRole("toolbar", { name: "Comment marks" });
    await view.user.click(within(bar).getByRole("button", { name: "Done" }));
    await expectWholeMap(map, item);
    expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull();
    expect(view.container.ownerDocument.activeElement).toBe(map);
  });

  test("after posting, a click on the map elsewhere ends the veil and keeps the comment tool", async () => {
    const { view, map, item } = await postedComment(hostAs("COMMENTER"));
    fireEvent.pointerDown(map, { button: 0, pointerId: 3, clientX: 30, clientY: 30 });
    fireEvent.pointerUp(map, { button: 0, pointerId: 3, clientX: 30, clientY: 30 });
    await expectWholeMap(map, item);
    expect(view.getByRole("toolbar", { name: "Comment marks" })).toBeTruthy();
  });

  test("after posting, the right button moves the map and keeps the comment looked at", async () => {
    const { map } = await postedComment(hostAs("COMMENTER"));
    fireEvent.pointerDown(map, { button: 2, pointerId: 4, clientX: 40, clientY: 40 });
    fireEvent.pointerMove(map, { pointerId: 4, clientX: 90, clientY: 90 });
    fireEvent.pointerUp(map, { button: 2, pointerId: 4, clientX: 90, clientY: 90 });
    expect(map.hasAttribute("data-veiled")).toBe(true);
  });

  test("hiding the side panel, or choosing another of its tabs, ends the veil", async () => {
    const first = await postedComment(hostAs("COMMENTER"));
    await first.view.user.click(first.view.getByRole("button", { name: "Hide the side panel" }));
    await expectWholeMap(first.map, null);
    cleanup();
    const second = await postedComment(hostAs("COMMENTER"));
    await second.view.user.click(second.view.getByRole("tab", { name: "Layers" }));
    await expectWholeMap(second.map, null);
  });

  test("a comment opened from the panel with Inspect ends with Escape on the map, a click on the map, or another tool", async () => {
    const host = hostAs("EDITOR");
    const view = await renderMap(host);
    host.comments.post(view.documentId, AIKO, { body: "Tree on the border.", anchor: region({ marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }], layer: "ground" }) });
    const map = view.getByRole("application");
    // The panel is made anew when its tab comes back, so the item is found again for every look.
    const look = async (): Promise<HTMLElement> => {
      await view.user.click(view.getByRole("tab", { name: "Comments" }));
      const panel = await view.findByRole("region", { name: "Comments on this map" });
      const item = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
      await view.user.click(within(item).getByRole("button", { name: "Show on the map" }));
      await waitFor(() => expect(map.hasAttribute("data-veiled")).toBe(true));
      expect(item.getAttribute("aria-current")).toBe("true");
      return item;
    };
    const escaped = await look();
    fireEvent.keyDown(map, { key: "Escape" });
    await expectWholeMap(map, escaped);
    await look();
    fireEvent.pointerDown(map, { button: 0, pointerId: 5, clientX: 300, clientY: 300 });
    fireEvent.pointerUp(map, { button: 0, pointerId: 5, clientX: 300, clientY: 300 });
    await expectWholeMap(map, null);
    const left = await look();
    await view.user.click(view.getByRole("button", { name: "Move the map (H)" }));
    await expectWholeMap(map, left);
  });

  test("the comment tool's status line says Escape leaves it", async () => {
    const view = await renderMap(hostAs("COMMENTER"));
    fireEvent.keyDown(view.getByRole("application"), { key: "m" });
    await view.findByRole("toolbar", { name: "Comment marks" });
    expect(gestureLine(view)).toContain("Escleave the comment tool");
  });

  test("a typed comment stays in the composer when Escape leaves the tool, and its marks come back with the tool", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
    const composer = await view.findByRole("form", { name: "New comment" });
    const text = within(composer).getByRole("textbox", { name: "What should change here?" });
    await view.user.type(text, "Half a thought");
    fireEvent.keyDown(text, { key: "Escape" });
    fireEvent.keyDown(map, { key: "Escape" });
    fireEvent.keyDown(map, { key: "Escape" });
    await waitFor(() => expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull());
    const kept = view.getByRole("form", { name: "New comment" });
    expect((within(kept).getByRole("textbox", { name: "What should change here?" }) as HTMLTextAreaElement).value).toBe("Half a thought");
    // The tool comes back with the draft's mark; the comment posted then carries it.
    fireEvent.keyDown(map, { key: "m" });
    const again = await view.findByRole("toolbar", { name: "Comment marks" });
    expect(within(again).getByText("1 mark")).toBeTruthy();
    await view.user.click(within(kept).getByRole("button", { name: "Post comment" }));
    await waitFor(() => expect(host.comments.threads(view.documentId)).toHaveLength(1));
    const posted = host.comments.threads(view.documentId)[0];
    expect(posted?.comments[0]?.body).toBe("Half a thought");
    expect((posted?.anchor?.data as { marks: unknown[] }).marks).toHaveLength(1);
  });

  test("a box marked and left with Escape, without a word written, is not part of the next comment", async () => {
    const host = hostAs("COMMENTER");
    const view = await renderMap(host);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    fireEvent.keyDown(map, { key: "Enter" });
    expect(within(bar).getByText("1 mark")).toBeTruthy();
    fireEvent.keyDown(map, { key: "Escape" });
    await waitFor(() => expect(view.queryByRole("toolbar", { name: "Comment marks" })).toBeNull());

    // Back with the tool, nothing is marked; the next comment carries only its own mark.
    fireEvent.keyDown(map, { key: "m" });
    const again = await view.findByRole("toolbar", { name: "Comment marks" });
    expect(within(again).getByText("Nothing marked yet")).toBeTruthy();
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    expect(within(again).getByText("1 mark")).toBeTruthy();
    await view.user.click(within(again).getByRole("button", { name: "Write the comment" }));
    const composer = await view.findByRole("form", { name: "New comment" });
    await view.user.click(within(composer).getByRole("checkbox", { name: "Attach a picture of the view" }));
    await view.user.type(within(composer).getByRole("textbox", { name: "What should change here?" }), "Only this one.");
    await view.user.click(within(composer).getByRole("button", { name: "Post comment" }));
    await waitFor(() => expect(host.comments.threads(view.documentId)).toHaveLength(1));
    expect((host.comments.threads(view.documentId)[0]?.anchor?.data as { marks: unknown[] }).marks).toHaveLength(1);
  });

  test("an empty composer closes with its marks when another tool is chosen", async () => {
    const view = await renderMap(hostAs("COMMENTER"));
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "m" });
    const bar = await view.findByRole("toolbar", { name: "Comment marks" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
    await view.findByRole("form", { name: "New comment" });
    await view.user.click(view.getByRole("button", { name: "Inspect (V)" }));
    await waitFor(() => expect(view.queryByRole("form", { name: "New comment" })).toBeNull());
    fireEvent.keyDown(map, { key: "m" });
    expect(within(await view.findByRole("toolbar", { name: "Comment marks" })).getByText("Nothing marked yet")).toBeTruthy();
  });

  describe("a comment written and not posted counts as unsaved", () => {
    const pending = (view: Awaited<ReturnType<typeof renderMap>>): string => view.document.handle.saveState.status;

    test("a new comment is pending until it is posted, and until it is discarded", async () => {
      const host = hostAs("EDITOR");
      const view = await renderMap(host);
      const map = view.getByRole("application");
      fireEvent.keyDown(map, { key: "m" });
      const bar = await view.findByRole("toolbar", { name: "Comment marks" });
      fireEvent.keyDown(map, { key: "Enter" });
      await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
      const composer = await view.findByRole("form", { name: "New comment" });
      expect(pending(view)).not.toBe("pending");
      await view.user.type(within(composer).getByRole("textbox"), "Not yet");
      expect(pending(view)).toBe("pending");
      // Nothing was posted by itself.
      await host.clock.advance(60_000);
      expect(host.comments.threads(view.documentId)).toHaveLength(0);
      expect(pending(view)).toBe("pending");

      await view.user.click(within(composer).getByRole("button", { name: "Discard" }));
      await waitFor(() => expect(pending(view)).not.toBe("pending"));
    });

    test("a new comment that is posted clears the draft", async () => {
      const host = hostAs("EDITOR");
      const view = await renderMap(host);
      const map = view.getByRole("application");
      fireEvent.keyDown(map, { key: "m" });
      const bar = await view.findByRole("toolbar", { name: "Comment marks" });
      fireEvent.keyDown(map, { key: "Enter" });
      await view.user.click(within(bar).getByRole("button", { name: "Write the comment" }));
      const composer = await view.findByRole("form", { name: "New comment" });
      await view.user.type(within(composer).getByRole("textbox"), "Posted");
      expect(pending(view)).toBe("pending");
      await view.user.click(within(composer).getByRole("button", { name: "Post comment" }));
      await waitFor(() => expect(host.comments.threads(view.documentId)).toHaveLength(1));
      await waitFor(() => expect(pending(view)).not.toBe("pending"));
    });

    test("a reply is pending until it is sent or cancelled", async () => {
      const host = hostAs("EDITOR");
      const view = await renderMap(host);
      host.comments.post(view.documentId, AIKO, { body: "About the whole map." });
      await view.user.click(view.getByRole("tab", { name: "Comments" }));
      const panel = await view.findByRole("region", { name: "Comments on this map" });
      const item = await within(panel).findByRole("listitem", { name: "Comment by Aiko" });
      await view.user.click(within(item).getByRole("button", { name: "Reply" }));
      await view.user.type(within(item).getByRole("textbox", { name: "Reply to Aiko" }), "Half");
      expect(pending(view)).toBe("pending");
      await view.user.click(within(item).getByRole("button", { name: "Cancel" }));
      await waitFor(() => expect(pending(view)).not.toBe("pending"));

      await view.user.click(within(item).getByRole("button", { name: "Reply" }));
      await view.user.type(within(item).getByRole("textbox", { name: "Reply to Aiko" }), "Done.");
      expect(pending(view)).toBe("pending");
      await view.user.click(within(item).getByRole("button", { name: "Send reply" }));
      await waitFor(() => expect(host.comments.threads(view.documentId)[0]?.comments).toHaveLength(2));
      await waitFor(() => expect(pending(view)).not.toBe("pending"));
    });

    test("an edit of one's own comment is pending until it is saved or cancelled", async () => {
      const host = hostAs("EDITOR");
      const view = await renderMap(host);
      await view.user.click(view.getByRole("tab", { name: "Comments" }));
      const panel = await view.findByRole("region", { name: "Comments on this map" });
      host.comments.post(view.documentId, { username: "mira", displayName: "Mira" }, { body: "Mine." });
      const item = await within(panel).findByRole("listitem");
      const startEdit = async (): Promise<HTMLElement> => {
        await view.user.click(within(item).getByRole("button", { name: "More for this comment" }));
        await view.user.click(await view.findByRole("menuitem", { name: "Edit" }));
        return within(item).getByRole("textbox", { name: "Edit" });
      };
      let box = await startEdit();
      expect(pending(view)).not.toBe("pending");
      await view.user.type(box, " More");
      expect(pending(view)).toBe("pending");
      await view.user.click(within(item).getByRole("button", { name: "Cancel" }));
      await waitFor(() => expect(pending(view)).not.toBe("pending"));

      box = await startEdit();
      await view.user.type(box, " More");
      expect(pending(view)).toBe("pending");
      await view.user.click(within(item).getByRole("button", { name: "Save" }));
      await waitFor(() => expect(host.comments.threads(view.documentId)[0]?.comments[0]?.body).toBe("Mine. More"));
      await waitFor(() => expect(pending(view)).not.toBe("pending"));
    });
  });
});

describe("a comment that is deleted while a person writes about it", () => {
  const MIRA = { username: "mira", displayName: "Mira" };
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("a reply to a thread that is gone stays readable until the person puts it away", async () => {
    const host = hostAs("EDITOR");
    const view = await renderMap(host);
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    host.comments.post(view.documentId, MIRA, { body: "Mine." });
    const item = await within(panel).findByRole("listitem");
    await view.user.click(within(item).getByRole("button", { name: "Reply" }));
    await view.user.type(within(item).getByRole("textbox", { name: "Reply to Mira" }), "The bridge is too low.");
    const thread = host.comments.threads(view.documentId)[0];
    act(() => host.comments.removeAs(view.documentId, thread?.id ?? "", thread?.comments[0]?.id ?? "", AIKO));
    await waitFor(() => expect(within(panel).queryByRole("textbox", { name: "Reply to Mira" })).toBeNull());
    expect(within(panel).getByText(/The bridge is too low\./)).toBeTruthy();
    await view.user.click(within(panel).getByRole("button", { name: "Dismiss" }));
    expect(within(panel).queryByText(/The bridge is too low\./)).toBeNull();
    expect(view.document.handle.saveState.status).not.toBe("pending");
  });

  test("an edit of a comment that is gone stays readable while its thread goes on", async () => {
    const host = hostAs("EDITOR");
    const view = await renderMap(host);
    await view.user.click(view.getByRole("tab", { name: "Comments" }));
    const panel = await view.findByRole("region", { name: "Comments on this map" });
    host.comments.post(view.documentId, MIRA, { body: "Mine." });
    const item = await within(panel).findByRole("listitem");
    await view.user.click(within(item).getByRole("button", { name: "Reply" }));
    await view.user.type(within(item).getByRole("textbox", { name: "Reply to Mira" }), "Answer.");
    await view.user.click(within(item).getByRole("button", { name: "Send reply" }));
    await waitFor(() => expect(host.comments.threads(view.documentId)[0]?.comments).toHaveLength(2));
    const thread = host.comments.threads(view.documentId)[0];
    await view.user.click(within(item).getAllByRole("button", { name: "More for this comment" })[0] ?? item);
    await view.user.click(await view.findByRole("menuitem", { name: "Edit" }));
    await view.user.type(within(item).getByRole("textbox", { name: "Edit" }), " The bridge is too low.");
    act(() => host.comments.removeAs(view.documentId, thread?.id ?? "", thread?.comments[0]?.id ?? "", AIKO));
    await waitFor(() => expect(within(panel).queryByRole("textbox", { name: "Edit" })).toBeNull());
    expect(within(panel).getByText(/Mine\. The bridge is too low\./)).toBeTruthy();
  });
});
