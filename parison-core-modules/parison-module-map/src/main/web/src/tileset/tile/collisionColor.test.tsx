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
 * Tests of the color collision is drawn in: the default stands out on any art and apart from the selection and the
 * conflict colors, every preset keeps its outline readable, the person's choice is kept for them across reloads and
 * never in the tileset, the canvases paint in it, and the selected shape is marked the same in every color.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import { TILESET } from "../../documents.ts";
import definition from "../../index.ts";
import { SHEET } from "../../view/fixture.test-support.ts";
import { COLLISION_PRESETS, collisionStyle, contrast, DARK_HALO, DEFAULT_COLLISION_COLOR, LIGHT_HALO, readCollisionColor } from "./collisionColor.ts";
import { TilesetView } from "../TilesetView.tsx";

/** A tileset document: a sheet of 16 tiles. */
const CONTENT = {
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

/** One recorded call or style change on a fake 2D context. */
interface Call {
  /** The canvas drawn on. */
  readonly canvas: HTMLCanvasElement;
  /** The method called, or the property set. */
  readonly name: string;
  /** The arguments, or the value set. */
  readonly args: readonly unknown[];
}

/** Every call on every fake context, in order. */
let calls: Call[] = [];

/**
 * Returns a 2D context that records every method call and every style set, and does nothing else.
 *
 * @param canvas - the canvas it belongs to
 * @returns the fake context
 */
function recordingContext(canvas: HTMLCanvasElement): CanvasRenderingContext2D {
  const state: Record<string, unknown> = { canvas };
  return new Proxy(state, {
    get(target, key) {
      if (typeof key !== "string") {
        return undefined;
      }
      if (key in target) {
        return target[key];
      }
      if (key === "measureText") {
        return () => ({ width: 0 });
      }
      if (key === "getImageData" || key === "createImageData") {
        return () => ({ data: new Uint8ClampedArray(4), width: 1, height: 1 });
      }
      return (...args: unknown[]) => {
        calls.push({ canvas, name: key, args });
      };
    },
    set(target, key, value) {
      if (typeof key === "string") {
        target[key] = value;
        calls.push({ canvas, name: key, args: [value] });
      }
      return true;
    },
  }) as unknown as CanvasRenderingContext2D;
}

/**
 * Renders the tileset editor on a host.
 *
 * @param host - the host, shared by a reload
 * @param reopen - the tileset to open again, or `undefined` for a new one
 * @returns the rendered view
 */
async function renderEditor(host: FakeHost, reopen?: string): Promise<Awaited<ReturnType<typeof renderView>>> {
  const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host, ...(reopen === undefined ? {} : { reopen }) });
  await view.host.clock.advance(0);
  return view;
}

/**
 * Returns a new host with the sheet's image.
 *
 * @returns the host
 */
function newHost(): FakeHost {
  return createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
}

/**
 * Chooses the third tile with the keys and returns the enlarged tile of its collision shapes.
 *
 * @param view - the view
 * @returns the enlarged tile
 */
function collisionOfThirdTile(view: Awaited<ReturnType<typeof renderView>>): HTMLElement {
  const palette = view.getByRole("group", { name: "Tiles of Meadow" });
  fireEvent.keyDown(palette, { key: "Home" });
  fireEvent.keyDown(palette, { key: "ArrowRight" });
  fireEvent.keyDown(palette, { key: "ArrowRight" });
  const details = view.getByRole("complementary", { name: "Tile details" });
  return within(details).getByRole("img", { name: "Collision shapes of tile 2" });
}

/**
 * Draws a rectangle on the enlarged tile by a drag.
 *
 * @param canvas - the enlarged tile
 * @param from - where the press starts, in CSS pixels
 * @param to - where it is let go
 */
function drag(canvas: HTMLElement, from: readonly [number, number], to: readonly [number, number]): void {
  fireEvent.pointerDown(canvas, { clientX: from[0], clientY: from[1], button: 0, pointerId: 1 });
  fireEvent.pointerMove(canvas, { clientX: to[0], clientY: to[1], buttons: 1, pointerId: 1 });
  fireEvent.pointerUp(canvas, { clientX: to[0], clientY: to[1], pointerId: 1 });
}

/**
 * Returns the stroke colors set on a canvas since the calls were last cleared.
 *
 * @param canvas - the canvas
 * @returns the colors, in order
 */
function strokesOn(canvas: HTMLCanvasElement): unknown[] {
  return calls.filter((call) => call.canvas === canvas && call.name === "strokeStyle").map((call) => call.args[0]);
}

/**
 * Returns the hue of a `#rrggbb` color in degrees.
 *
 * @param color - the color
 * @returns the hue, 0 to 360
 */
function hueOf(color: string): number {
  const [r, g, b] = [1, 3, 5].map((offset) => Number.parseInt(color.slice(offset, offset + 2), 16) / 255) as [number, number, number];
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  if (max === min) {
    return 0;
  }
  const d = max - min;
  const hue = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return (hue * 60 + 360) % 360;
}

describe("the color of collision", () => {
  beforeEach(() => {
    calls = [];
    vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(function (this: HTMLCanvasElement) {
      return recordingContext(this);
    } as never);
  });
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  test("the default stands out on light and dark art and apart from the selection's cobalt and the conflict's amber", () => {
    const style = collisionStyle(DEFAULT_COLLISION_COLOR);
    // On dark art the line carries the outline, on light art its dark halo does: both well over 3:1.
    expect(style.halo).toBe(DARK_HALO);
    expect(contrast(style.line, DARK_HALO)).toBeGreaterThanOrEqual(4.5);
    expect(contrast(DARK_HALO, "#ffffff")).toBeGreaterThanOrEqual(4.5);
    // Against mid-grey art, the grey on grey the old drawing was lost in, one of the two still stands out by 3:1.
    expect(Math.max(contrast(style.line, "#7f7f7f"), contrast(style.halo, "#7f7f7f"))).toBeGreaterThanOrEqual(3);
    const distance = (a: number, b: number): number => Math.min(Math.abs(a - b), 360 - Math.abs(a - b));
    for (const other of ["#145ec1", "#2a71d6", "#8e6a05", "#d58206", "#b45309"]) {
      expect(distance(hueOf(DEFAULT_COLLISION_COLOR), hueOf(other))).toBeGreaterThanOrEqual(25);
    }
  });

  test("every preset and any color of the person's own keeps an outline of at least 3:1 against its halo", () => {
    for (const color of [...COLLISION_PRESETS.map((preset) => preset.color), "#000000", "#ffffff", "#1a1a1a", "#808080", "#0000ff", "#00ff00"]) {
      const style = collisionStyle(color);
      expect(contrast(style.line, style.halo), color).toBeGreaterThanOrEqual(3);
      expect([DARK_HALO, LIGHT_HALO]).toContain(style.halo);
    }
  });

  test("a stored color is read only as #rrggbb, and anything else falls back to the default", () => {
    expect(readCollisionColor("#FF8A00")).toBe("#ff8a00");
    expect(readCollisionColor(" #22d3ee ")).toBe("#22d3ee");
    for (const bad of ["red", "#fff", "#ff8a0", "rgb(1,2,3)", 7, null, {}]) {
      expect(readCollisionColor(bad)).toBeUndefined();
    }
    expect(collisionStyle("nonsense").line).toBe(DEFAULT_COLLISION_COLOR);
  });

  test("a preset chosen beside the collision shapes is kept for the person across a reload and never written into the tileset", async () => {
    const host = newHost();
    const first = await renderEditor(host);
    collisionOfThirdTile(first);
    const red = first.getByRole("radio", { name: "Red" });
    expect((red as HTMLInputElement).checked).toBe(true);
    fireEvent.click(first.getByRole("radio", { name: "Orange" }));
    await first.host.clock.advance(0);
    expect((first.getByRole("radio", { name: "Orange" }) as HTMLInputElement).checked).toBe(true);
    expect(host.preferences("person", "core.map")["collisionColor"]).toBe("#ff8a00");
    expect(JSON.stringify(first.content())).not.toContain("ff8a00");
    cleanup();

    const again = await renderEditor(host, first.documentId);
    collisionOfThirdTile(again);
    expect((again.getByRole("radio", { name: "Orange" }) as HTMLInputElement).checked).toBe(true);
    expect(again.getByText("Only you see collision in this color; it is not saved in the tileset.")).toBeTruthy();
  });

  test("a color of the person's own, from the browser's picker, is stored once the picker closes and shown by its code", async () => {
    const host = newHost();
    const view = await renderEditor(host);
    collisionOfThirdTile(view);
    const own = view.getByLabelText("Your own color") as HTMLInputElement;
    own.value = "#3355ff";
    fireEvent.input(own);
    // Moving through the picker stores nothing yet.
    expect(host.preferences("person", "core.map")["collisionColor"]).toBeUndefined();
    fireEvent.change(own);
    await view.host.clock.advance(0);
    expect(host.preferences("person", "core.map")["collisionColor"]).toBe("#3355ff");
    expect(view.getByLabelText("Your own color, #3355ff")).toBeTruthy();
    expect(view.getAllByRole("radio").every((radio) => !(radio as HTMLInputElement).checked)).toBe(true);
  });

  test("the enlarged tile and the sheet paint the shapes in the chosen color, and the selected shape is framed in black and white whatever the color", async () => {
    const view = await renderEditor(newHost());
    const enlarged = collisionOfThirdTile(view);
    const canvas = enlarged.querySelector("canvas") as HTMLCanvasElement;
    drag(enlarged, [30, 30], [60, 46]);
    await view.host.clock.advance(0);
    expect(strokesOn(canvas)).toContain(DEFAULT_COLLISION_COLOR);
    expect(strokesOn(canvas)).toContain(DARK_HALO);

    for (const color of ["#22d3ee", "#ffffff", "#ff3048"]) {
      calls = [];
      const preset = COLLISION_PRESETS.find((candidate) => candidate.color === color);
      fireEvent.click(view.getByRole("radio", { name: preset?.name === "white" ? "White" : preset?.name === "cyan" ? "Cyan" : "Red" }));
      await view.host.clock.advance(0);
      expect(strokesOn(canvas), color).toContain(color);
      expect(calls.some((call) => call.canvas === canvas && call.name === "fillStyle" && call.args[0] === `${color}4d`), color).toBe(true);
      // The sheet's thumbnails of the tile carry the same color.
      expect(calls.some((call) => call.canvas !== canvas && call.name === "strokeStyle" && call.args[0] === color), color).toBe(true);
      // Nothing is selected: no dashed frame.
      expect(calls.some((call) => call.canvas === canvas && call.name === "setLineDash" && (call.args[0] as number[]).length > 0)).toBe(false);

      calls = [];
      drag(enlarged, [40, 24], [40, 24]);
      await view.host.clock.advance(0);
      expect(view.getByText("Rectangle 1 selected")).toBeTruthy();
      // The selection: a white line under a black dashed one, a stronger wash, and white handles with a black edge.
      const mine = calls.filter((call) => call.canvas === canvas);
      const dashed = mine.findIndex((call) => call.name === "setLineDash" && (call.args[0] as number[]).length > 0);
      expect(dashed, color).toBeGreaterThan(0);
      expect(mine.slice(dashed).find((call) => call.name === "strokeStyle")?.args[0]).toBe("#000000");
      expect(mine.some((call) => call.name === "fillStyle" && call.args[0] === `${color}80`)).toBe(true);
      expect(mine.filter((call) => call.name === "fillRect").length).toBeGreaterThanOrEqual(4);
      fireEvent.keyDown(enlarged, { key: "Escape" });
      await view.host.clock.advance(0);
    }
  });
});
