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
 * Tests of the tile palette's pointer handling outside a view: cancelled drags and the dock's cursor.
 *
 * @packageDocumentation
 */

import { cleanup, fireEvent, render } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { readTileset } from "../../model/head.ts";
import { MAP_CONTENT } from "../fixture.test-support.ts";
import { TilePalette } from "./TilePalette.tsx";

/** The fixture's sheet: 4 × 4 tiles of 16 pixels, drawn at 4 times, so a tile is 64 CSS pixels across. */
const TILESET = readTileset((MAP_CONTENT.head as { readonly tilesets: readonly { readonly embedded: unknown }[] }).tilesets[0]?.embedded);

/**
 * Renders a palette that chooses blocks, and records what it reports.
 *
 * @param withClicks - whether clicks choose tiles, as in the tileset editor, or a press does, as in the map's dock
 * @returns the palette and the records
 */
function renderPalette(withClicks: boolean): { readonly palette: HTMLElement; readonly ranges: [number, number, boolean][]; readonly cursors: [number, string][] } {
  const ranges: [number, number, boolean][] = [];
  const cursors: [number, string][] = [];
  const view = render(
    <TilePalette
      tileset={TILESET}
      image={() => null}
      zoom={4}
      width={400}
      cursor={null}
      hover={null}
      onHover={() => undefined}
      onCursor={(id, how) => cursors.push([id, how])}
      label="Tiles"
      onRange={(from, to, done) => ranges.push([from, to, done])}
      {...(withClicks ? { onClickTile: () => undefined } : {})}
    />,
  );
  return { palette: view.getByRole("group", { name: "Tiles" }), ranges, cursors };
}

describe("the tile palette's drags", () => {
  afterEach(cleanup);

  test("a drag the browser cancels ends there: hovering afterwards does not stretch a block", () => {
    const { palette, ranges } = renderPalette(true);
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 70, clientY: 4, buttons: 1, pointerId: 1 });
    fireEvent.pointerCancel(palette, { pointerId: 1 });
    const before = ranges.length;
    fireEvent.pointerMove(palette, { clientX: 200, clientY: 200, buttons: 0, pointerId: 1 });
    expect(ranges.length, "no block follows the hover").toBe(before);
  });

  test("in the map's dock, the cursor goes where a drag ended", () => {
    const { palette, cursors } = renderPalette(false);
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 70, clientY: 70, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 70, clientY: 70, pointerId: 1 });
    fireEvent.click(palette, { clientX: 70, clientY: 70 });
    expect(cursors.at(-1)).toEqual([5, "click"]);
  });

  test("a drag from low and right inside one tile to low and right inside another takes both tiles and those between", () => {
    const { palette, ranges } = renderPalette(false);
    // Tile 0 spans 0..64 CSS pixels; 63 lies in its last pixel. Tile 5 is the second column of the second row.
    fireEvent.pointerDown(palette, { clientX: 63, clientY: 63, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 127, clientY: 127, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 127, clientY: 127, pointerId: 1 });
    expect(ranges.at(-1)?.slice(0, 2)).toEqual([0, 5]);
  });
});
