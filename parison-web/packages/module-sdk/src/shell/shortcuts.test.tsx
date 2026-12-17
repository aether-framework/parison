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
 * Tests of a view's shortcuts reaching the host's shortcut sheet.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { documentType } from "../define/define.ts";
import { useShortcuts } from "./shortcuts.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** The test document type. */
const MAP = documentType<{ readonly tiles: number }>("acme.tilemap", "map", { parse: (content) => content as { readonly tiles: number } });

/**
 * A view with a brush key, and an eraser key once switched on.
 *
 * @returns the view
 */
function MapView(): ReactElement {
  const [eraser, setEraser] = useState(false);
  useShortcuts([
    { title: "Map", shortcuts: [{ keys: "B", action: "Brush" }, ...(eraser ? [{ keys: "E", action: "Eraser" }] : [])] },
  ]);
  return (
    <button type="button" onClick={() => setEraser(true)}>
      eraser
    </button>
  );
}

describe("useShortcuts", () => {
  test("reports the view's shortcuts, follows a change, and drops them when the view goes", async () => {
    const view = await renderView(MapView, { documentType: MAP, content: { tiles: 0 } });
    expect(view.host.shortcutsOf(view.documentId)).toEqual([{ title: "Map", shortcuts: [{ keys: "B", action: "Brush" }] }]);
    await view.user.click(view.getByRole("button", { name: "eraser" }));
    expect(view.host.shortcutsOf(view.documentId)?.[0]?.shortcuts).toHaveLength(2);
    act(() => view.unmount());
    expect(view.host.shortcutsOf(view.documentId)).toBeNull();
  });
});
