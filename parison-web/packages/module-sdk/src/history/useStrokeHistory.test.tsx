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
 * Tests of the stroke journal hook against the fake host: strokes painted live are listed newest first, one entry per
 * stroke however many slices it took, and pages follow.
 *
 * @packageDocumentation
 */

import { cleanup } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { documentType } from "../define/define.ts";
import { useGrid } from "../grid/hooks.ts";
import { SLICE_MS } from "../grid/model.ts";
import { renderView } from "../testing/renderView.ts";
import { useStrokeHistory } from "./useStrokeHistory.ts";

/** The test document type, stored in parts. */
const CANVAS = documentType<{ readonly head: object; readonly parts: Readonly<Record<string, unknown>> }>("acme.maps", "canvas");

/**
 * A view that paints and lists the strokes.
 *
 * @returns the view
 */
function StrokesView(): ReactElement {
  const ground = useGrid({ part: "tiles", layer: "ground", viewport: { x: 0, y: 0, width: 64, height: 64 } });
  const history = useStrokeHistory({ pageSize: 2 });
  return (
    <div>
      <output aria-label="status">{history.status}</output>
      <output aria-label="strokes">{history.strokes.map((stroke) => `${stroke.kind}:${String(stroke.count)}@${String(stroke.box.x)},${String(stroke.box.y)}+${String(stroke.box.width)}x${String(stroke.box.height)}`).join(" ")}</output>
      <output aria-label="more">{String(history.hasMore)}</output>
      <button
        type="button"
        onClick={() => {
          const stroke = ground.beginStroke("Painted");
          stroke.paint([[1, 1, 3]]);
          stroke.paint([[2, 1, 3], [40, 3, 3]]);
          stroke.end();
        }}
      >
        Paint
      </button>
      <button type="button" onClick={() => ground.fill({ x: 0, y: 10, width: 4, height: 2 }, 2)}>
        Fill
      </button>
      <button type="button" onClick={() => ground.clear({ x: 0, y: 20, width: 1, height: 1 })}>
        Clear
      </button>
      <button type="button" onClick={history.refresh}>
        Refresh
      </button>
      <button type="button" onClick={history.more}>
        More
      </button>
    </div>
  );
}

describe("useStrokeHistory", () => {
  afterEach(cleanup);

  test("lists live strokes newest first, one entry per stroke, page by page", async () => {
    const view = await renderView(StrokesView, { documentType: CANVAS, content: { head: {}, parts: {} }, parted: true });
    await view.host.clock.advance(0);
    expect(view.getByLabelText("status").textContent).toBe("ready");
    expect(view.getByLabelText("strokes").textContent).toBe("");
    for (const name of ["Paint", "Fill", "Clear"]) {
      await view.user.click(view.getByRole("button", { name }));
      await view.host.clock.advance(SLICE_MS);
    }
    await view.user.click(view.getByRole("button", { name: "Refresh" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("strokes").textContent).toBe("clear:1@0,20+1x1 fill:8@0,10+4x2");
    expect(view.getByLabelText("more").textContent).toBe("true");
    await view.user.click(view.getByRole("button", { name: "More" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("strokes").textContent).toBe("clear:1@0,20+1x1 fill:8@0,10+4x2 paint:3@1,1+40x3");
    expect(view.getByLabelText("more").textContent).toBe("false");
  });
});
