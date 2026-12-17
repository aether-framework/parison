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
 * Tests that the tileset view's own zoom settles when its tiles bring up a scroll bar, against a box that lays out as
 * a browser with classic scroll bars does: a vertical bar takes its width from the room the tiles wrap in.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { TILESET } from "../documents.ts";
import definition from "../index.ts";
import { SHEET } from "../view/fixture.test-support.ts";
import { TilesetView } from "./TilesetView.tsx";

/** The width a classic vertical scroll bar takes, in CSS pixels. */
const BAR = 15;

/** The sizes of an image collection's own images, one per tile, the largest 192 × 128 as in a building set. */
const SIZES: readonly (readonly [number, number])[] = [
  [192, 128], [48, 80], [32, 48], [32, 48], [16, 16], [16, 16], [32, 32], [32, 16], [48, 32], [48, 32], [32, 16], [32, 16], [32, 32],
];

/** An image-collection tileset: no sheet, every tile its own image, the tile size the largest of them. */
const COLLECTION = {
  name: "Alpine",
  tileWidth: 192,
  tileHeight: 128,
  tileCount: SIZES.length,
  columns: 0,
  className: "",
  image: null,
  properties: [],
  wangSets: [],
  tiles: SIZES.map(([width, height], id) => ({ id, image: { source: `sprite${id}.png`, file: { asset: SHEET }, width, height, variants: [] } })),
};

/** The resize observers the view created, called back by hand as a browser calls them after a layout. */
const observers: { callback: ResizeObserverCallback; observer: ResizeObserver }[] = [];

/** A resize observer that only records its callback. */
class ManualResizeObserver {
  /**
   * Records the callback.
   *
   * @param callback - called after a layout that changed an observed box
   */
  constructor(callback: ResizeObserverCallback) {
    observers.push({ callback, observer: this as unknown as ResizeObserver });
  }

  /** Does nothing: the test calls back by hand. */
  observe(): void {}

  /** Does nothing. */
  unobserve(): void {}

  /** Does nothing. */
  disconnect(): void {}
}

afterEach(() => {
  cleanup();
  observers.length = 0;
  vi.unstubAllGlobals();
});

/**
 * Makes the palette's scroll box lay out as a browser does: the box is `outer` CSS pixels across and `high` high with
 * a padding of 16 on each side, and a vertical scroll bar shows (taking {@link BAR} pixels of its client width)
 * whenever the tiles are higher than the room inside it. With `stableGutter` the bar's room stays reserved, shown or
 * not.
 *
 * @param box - the scroll box
 * @param outer - its width, scroll bar included
 * @param high - its height
 * @param stableGutter - whether the bar's room is always reserved
 */
function layOut(box: HTMLElement, outer: number, high: number, stableGutter: boolean): void {
  const tilesHigh = (): number => {
    const sized = [...box.querySelectorAll<HTMLElement>("*")].find((element) => element.style.height.endsWith("px"));
    return sized === undefined ? 0 : Number.parseFloat(sized.style.height);
  };
  const bar = (): boolean => stableGutter || tilesHigh() + 32 > high;
  Object.defineProperty(box, "offsetWidth", { configurable: true, get: () => outer });
  Object.defineProperty(box, "clientHeight", { configurable: true, get: () => high });
  Object.defineProperty(box, "clientWidth", { configurable: true, get: () => outer - (bar() ? BAR : 0) });
}

describe("the zoom of an image collection", () => {
  test.each([
    ["a classic scroll bar", false],
    ["a reserved scroll bar gutter", true],
  ])("settles after at most one change of its own when its tiles bring up %s", async (_name, stableGutter) => {
    vi.stubGlobal("ResizeObserver", ManualResizeObserver);
    const host = createFakeHost({ assets: [{ id: SHEET, name: "sprite.png", width: 192, height: 128 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: COLLECTION, module: definition, host });
    await view.host.clock.advance(0);
    const box = view.container.querySelector<HTMLElement>("[data-palette-scroll]");
    if (box === null) {
      throw new Error("the palette's scroll box is missing");
    }
    // 1190 across: 1158 of room shows the tiles at 150 %, high enough for a bar; 1143 shows them at 100 %, low enough
    // for none. A browser calls the observer back after every layout that changed the box's client width.
    layOut(box, 1190, 500, stableGutter);
    const zoomText = (): string => view.getAllByText(/^\d+ %$/)[0]?.textContent ?? "";
    const shown: string[] = [];
    let width = -1;
    for (let layout = 0; layout < 12 && box.clientWidth !== width; layout++) {
      width = box.clientWidth;
      act(() => observers.forEach(({ callback, observer }) => callback([], observer)));
      if (shown.at(-1) !== zoomText()) {
        shown.push(zoomText());
      }
    }
    expect(box.clientWidth, "the layout settles: the observer has nothing more to report").toBe(width);
    expect(shown.length, `zooms shown without any input: ${shown.join(" → ")}`).toBeLessThanOrEqual(2);
    // Later layouts with nothing changed keep the zoom.
    const settled = zoomText();
    act(() => observers.forEach(({ callback, observer }) => callback([], observer)));
    expect(zoomText()).toBe(settled);
  });
});
