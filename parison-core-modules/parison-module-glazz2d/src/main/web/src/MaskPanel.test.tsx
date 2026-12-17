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
 * Tests of the collision mask panel in the tileset editor, with the props the Map module hands it.
 *
 * @packageDocumentation
 */

import type { TilesetPanelContribution, TilesetPanelProps } from "@parison-api/core.map";
import { ContributionOutlet, documentType } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import { renderContribution, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent } from "@testing-library/react";
import { useEffect, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import definition from "./index.ts";
import { haloOf, MaskPanel } from "./MaskPanel.tsx";

/**
 * Renders the module's mask panel as the tileset editor does.
 *
 * @param props - what the editor hands the panel
 * @returns the rendered panel, once it loaded
 */
async function renderPanel(props: TilesetPanelProps): Promise<Awaited<ReturnType<typeof renderContribution>>> {
  const view = await renderContribution(definition, "core.map/tileset-panels@1", "mask", {
    render: (panel) => <ContributionOutlet contribution={panel} load={panel.value.load} props={props} fallback="failed" />,
  });
  await view.findByText(/Kind of ground|Add a mask|The mask is/);
  return view;
}

/** What the panel stored, by call. */
type Stored = { readonly data: unknown; readonly label: string }[];

/**
 * Returns the props of a 4 × 2 tile.
 *
 * @param stored - receives every stored payload
 * @param data - the tile's mask, or `null`
 * @param canEdit - whether the person may edit
 * @returns the props
 */
function propsOf(stored: Stored, data: unknown, canEdit = true): TilesetPanelProps {
  return {
    tileset: { documentId: "t1", name: "Docks", tileWidth: 4, tileHeight: 2 },
    tile: { id: 7, className: "", properties: {}, width: 4, height: 2 },
    payload: data === null ? null : { version: 1, data },
    canEdit,
    collisionColor: "#ff3048",
    drawTile: () => true,
    setPayload: (next, label) => {
      stored.push({ data: next, label });
      return "applied";
    },
    changePayload: (update, label) => {
      const next = update(data === null ? null : { version: 1, data });
      if (next === undefined) {
        return "unchanged";
      }
      stored.push({ data: next, label });
      return "applied";
    },
    keepDraft: (draft) => stored.push({ data: draft.text, label: draft.message }),
  };
}

describe("the collision mask panel", () => {
  afterEach(cleanup);

  test("adds a mask of the tile's size to a tile without one", async () => {
    const stored: Stored = [];
    const view = await renderPanel(propsOf(stored, null));
    await view.user.click(view.getByRole("button", { name: "Add a mask" }));
    expect(stored).toEqual([{ data: { kind: "solid", rows: ["....", "...."] }, label: "Added a collision mask to tile 7" }]);
  });

  test("switches a pixel at the keyboard cursor and fills, inverts and removes the mask", async () => {
    const stored: Stored = [];
    const view = await renderPanel(propsOf(stored, { kind: "deck", rows: ["#...", "...."] }));
    const canvas = view.getByRole("img", { name: /Collision mask of tile 7, 1 of 8 pixels solid/ });
    fireEvent.keyDown(canvas, { key: "ArrowRight" });
    fireEvent.keyDown(canvas, { key: " " });
    expect(stored.at(-1)).toEqual({ data: { kind: "deck", rows: ["##..", "...."] }, label: "Changed the collision mask of tile 7" });
    await view.user.click(view.getByRole("button", { name: "Invert" }));
    expect(stored.at(-1)?.data).toEqual({ kind: "deck", rows: [".###", "####"] });
    await view.user.click(view.getByRole("button", { name: "Remove the mask" }));
    expect(stored.at(-1)).toEqual({ data: null, label: "Removed the collision mask of tile 7" });
  });

  test("paints a drag as one step, freeing pixels when it starts on a solid one", async () => {
    const stored: Stored = [];
    const view = await renderPanel(propsOf(stored, { kind: "deck", rows: ["####", "...."] }));
    const canvas = view.getByRole("img", { name: /Collision mask of tile 7/ });
    // The tile is drawn 16 screen pixels to the pixel; the drag jumps along the top row from the first pixel to the third, and the pixel between them is freed too.
    fireEvent.pointerDown(canvas, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(canvas, { clientX: 40, clientY: 4, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 40, clientY: 4, pointerId: 1 });
    expect(stored).toEqual([{ data: { kind: "deck", rows: ["...#", "...."] }, label: "Changed the collision mask of tile 7" }]);
  });

  test("frees pixels with Alt whatever the first one is, and withdraws a drag with Escape", async () => {
    const stored: Stored = [];
    const view = await renderPanel(propsOf(stored, { kind: "deck", rows: ["#.##", "...."] }));
    const canvas = view.getByRole("img", { name: /Collision mask of tile 7/ });
    fireEvent.pointerDown(canvas, { clientX: 20, clientY: 4, button: 0, pointerId: 1, altKey: true });
    fireEvent.pointerMove(canvas, { clientX: 40, clientY: 4, pointerId: 1, altKey: true });
    fireEvent.pointerUp(canvas, { clientX: 40, clientY: 4, pointerId: 1 });
    expect(stored).toEqual([{ data: { kind: "deck", rows: ["#..#", "...."] }, label: "Changed the collision mask of tile 7" }]);
    fireEvent.pointerDown(canvas, { clientX: 4, clientY: 20, button: 0, pointerId: 1 });
    fireEvent.keyDown(canvas, { key: "Escape" });
    fireEvent.pointerMove(canvas, { clientX: 60, clientY: 20, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 60, clientY: 20, pointerId: 1 });
    expect(stored, "nothing was stored for the withdrawn drag").toHaveLength(1);
  });

  test("refuses a kind the engine cannot read and takes a valid one", async () => {
    const stored: Stored = [];
    const view = await renderPanel(propsOf(stored, { kind: "deck", rows: ["#...", "...."] }));
    const kind = view.getByLabelText("Kind of ground");
    fireEvent.change(kind, { target: { value: "Water!" } });
    fireEvent.keyDown(kind, { key: "Enter" });
    expect(view.getByText("1 to 64 lower-case letters, digits, _ and -.")).toBeTruthy();
    expect(stored).toEqual([]);
    fireEvent.change(kind, { target: { value: "water" } });
    fireEvent.keyDown(kind, { key: "Enter" });
    expect(stored).toEqual([{ data: { kind: "water", rows: ["#...", "...."] }, label: "Changed the collision mask of tile 7" }]);
  });

  test("shows a viewer the mask without anything to change, and a mask of another size with the way to replace it", async () => {
    const stored: Stored = [];
    const viewer = await renderPanel(propsOf(stored, { kind: "deck", rows: ["#...", "...."] }, false));
    expect(viewer.getByText("Kind of ground: deck")).toBeTruthy();
    expect(viewer.queryByRole("button")).toBeNull();
    cleanup();
    const odd = await renderPanel(propsOf(stored, { kind: "deck", rows: ["##", "##"] }));
    expect(odd.getByText(/The mask is 2 × 2 pixels, the tile 4 × 2/)).toBeTruthy();
    await odd.user.click(odd.getByRole("button", { name: "Replace with a mask of the tile's size" }));
    expect(stored.at(-1)?.data).toEqual({ kind: "deck", rows: ["....", "...."] });
  });
});

/** Sets the payload the held panel sees, as another person's save does; set by the holder after it renders. */
let liveSetter: ((data: unknown) => void) | null = null;

/**
 * Holds the payload as the tileset editor does, so stored masks show and another person's change can arrive.
 *
 * @param props - the panel, the first payload and what receives stores
 * @returns the panel
 */
function Holder(props: { readonly panel: ResolvedContribution<TilesetPanelContribution>; readonly first: unknown; readonly stored: Stored }): ReactElement {
  const [data, setData] = useState<unknown>(props.first);
  useEffect(() => {
    liveSetter = setData;
  }, []);
  const base = propsOf(props.stored, data);
  return (
    <ContributionOutlet
      contribution={props.panel}
      load={props.panel.value.load}
      props={{
        ...base,
        setPayload: (next, label) => {
          props.stored.push({ data: next, label });
          setData(next);
          return "applied";
        },
        changePayload: (update, label) => {
          const next = update(data === null ? null : { version: 1, data });
          if (next === undefined) {
            return "unchanged";
          }
          props.stored.push({ data: next, label });
          setData(next);
          return "applied";
        },
      }}
      fallback="failed"
    />
  );
}

describe("the collision mask panel, live", () => {
  afterEach(cleanup);

  test("writes only the pixels a drag touched, so another person's pixels painted meanwhile stay", async () => {
    const stored: Stored = [];
    const view = await renderContribution(definition, "core.map/tileset-panels@1", "mask", {
      render: (panel) => <Holder panel={panel} first={{ kind: "deck", rows: ["....", "...."] }} stored={stored} />,
    });
    const canvas = await view.findByRole("img", { name: /Collision mask of tile 7/ });
    fireEvent.pointerDown(canvas, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    act(() => liveSetter?.({ kind: "deck", rows: ["....", "...#"] }));
    fireEvent.pointerMove(canvas, { clientX: 20, clientY: 4, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 20, clientY: 4, pointerId: 1 });
    expect(stored.at(-1)?.data).toEqual({ kind: "deck", rows: ["##..", "...#"] });
  });

  test("says that a drag was withdrawn, and the next Escape puts the pixel cursor away", async () => {
    const stored: Stored = [];
    const view = await renderPanel(propsOf(stored, { kind: "deck", rows: ["....", "...."] }));
    const canvas = view.getByRole("img", { name: /Collision mask of tile 7/ });
    expect(view.getByText(/Drag paints solid pixels/), "the gestures are told, not only to screen readers").toBeTruthy();
    fireEvent.pointerDown(canvas, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.keyDown(canvas, { key: "Escape" });
    fireEvent.pointerUp(canvas, { clientX: 4, clientY: 4, pointerId: 1 });
    expect(view.getByText("Painting withdrawn; the mask is unchanged.")).toBeTruthy();
    fireEvent.keyDown(canvas, { key: "ArrowRight" });
    expect(canvas.getAttribute("aria-label")).toContain("Pixel 1, 0");
    fireEvent.keyDown(canvas, { key: "Escape" });
    expect(canvas.getAttribute("aria-label")).not.toContain("Pixel");
    expect(stored).toEqual([]);
  });

  test("a tile larger than a mask can be says so, and offers nothing to paint", async () => {
    const stored: Stored = [];
    const props = propsOf(stored, null);
    const view = await renderContribution(definition, "core.map/tileset-panels@1", "mask", {
      render: (panel) => <ContributionOutlet contribution={panel} load={panel.value.load} props={{ ...props, tile: { ...props.tile, width: 300, height: 300 } }} fallback="failed" />,
    });
    expect(await view.findByText("This tile is 300 × 300 pixels. A Glazz2D mask has at most 256 pixels per side, so this tile cannot carry one.")).toBeTruthy();
    expect(view.queryByRole("button")).toBeNull();
  });

  test("a mask this panel cannot read is said and kept, and replaced only when asked", async () => {
    const stored: Stored = [];
    const props = propsOf(stored, { kind: "deck", rows: ["##", "##"] });
    const view = await renderContribution(definition, "core.map/tileset-panels@1", "mask", {
      render: (panel) => <ContributionOutlet contribution={panel} load={panel.value.load} props={{ ...props, payload: { version: 2, data: { kind: "deck", rows: ["##"] } } }} fallback="failed" />,
    });
    expect(await view.findByText("This tile carries a mask of data version 2 that this panel cannot show. It is kept as it is.")).toBeTruthy();
    expect(stored).toEqual([]);
    await view.user.click(view.getByRole("button", { name: "Replace it with an empty mask of the tile's size" }));
    expect(stored.at(-1)?.data).toEqual({ kind: "solid", rows: ["....", "...."] });
  });

  test("after the mask is removed the focus goes to Add a mask, and after it is added to the mask", async () => {
    const stored: Stored = [];
    const view = await renderContribution(definition, "core.map/tileset-panels@1", "mask", {
      render: (panel) => <Holder panel={panel} first={{ kind: "deck", rows: ["#...", "...."] }} stored={stored} />,
    });
    await view.user.click(await view.findByRole("button", { name: "Remove the mask" }));
    expect(globalThis.document.activeElement?.textContent).toBe("Add a mask");
    await view.user.click(globalThis.document.activeElement as HTMLElement);
    expect(globalThis.document.activeElement?.getAttribute("role"), "the new mask takes the focus, where the person paints next").toBe("img");
    expect(globalThis.document.activeElement?.getAttribute("tabindex")).toBe("0");
  });
});

describe("the mask in the person's collision color", () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  test("solid pixels are washed in the color the editor hands the panel, edged in it over a halo that stands apart from it", async () => {
    const styles: unknown[] = [];
    vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(function (this: HTMLCanvasElement) {
      const state: Record<string, unknown> = { canvas: this };
      return new Proxy(state, {
        get: (target, key) => (typeof key === "string" && key in target ? target[key] : () => undefined),
        set: (target, key, value) => {
          if (key === "fillStyle" || key === "strokeStyle") {
            styles.push(value);
          }
          target[key as string] = value;
          return true;
        },
      });
    } as never);
    await renderPanel({ ...propsOf([], { kind: "deck", rows: ["##..", "...."] }), collisionColor: "#22d3ee" });
    expect(styles).toContain("#22d3ee73");
    expect(styles).toContain("#22d3ee");
    expect(styles).toContain("#0b0d10");
    expect(styles).not.toContain("rgb(16 20 24 / 0.7)");
  });

  test("a dark color gets a white halo and a light one a near-black halo", () => {
    expect(haloOf("#ff3048")).toBe("#0b0d10");
    expect(haloOf("#ffffff")).toBe("#0b0d10");
    expect(haloOf("#000000")).toBe("#ffffff");
    expect(haloOf("#1a237e")).toBe("#ffffff");
  });
});

/**
 * Renders the panel inside a view, as the map's tileset editor does, with a button that takes the panel away.
 *
 * @param props - the panel's props
 * @returns the rendered view
 */
async function renderInView(props: TilesetPanelProps): Promise<Awaited<ReturnType<typeof renderView>>> {
  function Embedding(): ReactElement {
    const [open, setOpen] = useState(true);
    return (
      <>
        <button type="button" onClick={() => setOpen(false)}>
          Choose another tile
        </button>
        {open ? <MaskPanel {...props} /> : null}
      </>
    );
  }
  return renderView(Embedding, { documentType: documentType<unknown>("core.glazz2d", "probe"), content: {}, module: definition });
}

describe("a kind typed and not stored yet", () => {
  afterEach(cleanup);

  test("is not shown as saved and is stored when the page goes away", async () => {
    const stored: Stored = [];
    const view = await renderInView(propsOf(stored, { kind: "deck", rows: ["#...", "...."] }));
    fireEvent.change(view.getByLabelText("Kind of ground"), { target: { value: "water" } });
    expect(stored).toEqual([]);
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(stored).toEqual([{ data: { kind: "water", rows: ["#...", "...."] }, label: "Changed the collision mask of tile 7" }]);
  });

  test("is stored once when the panel goes away without leaving the field", async () => {
    const stored: Stored = [];
    const view = await renderInView(propsOf(stored, { kind: "deck", rows: ["#...", "...."] }));
    fireEvent.change(view.getByLabelText("Kind of ground"), { target: { value: "water" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.click(view.getByRole("button", { name: "Choose another tile" }));
    await view.host.clock.advance(0);
    expect(stored).toEqual([{ data: { kind: "water", rows: ["#...", "...."] }, label: "Changed the collision mask of tile 7" }]);
  });

  test("that is no kind stays in the field, unsaved, and is handed to the kept texts when the panel goes", async () => {
    const stored: Stored = [];
    const view = await renderInView(propsOf(stored, { kind: "deck", rows: ["#...", "...."] }));
    const kind = view.getByLabelText("Kind of ground") as HTMLInputElement;
    fireEvent.change(kind, { target: { value: "Water!" } });
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(stored).toEqual([]);
    expect(kind.value).toBe("Water!");
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.click(view.getByRole("button", { name: "Choose another tile" }));
    await view.host.clock.advance(0);
    expect(stored.map((entry) => entry.data)).toEqual(["Water!"]);
  });
});
