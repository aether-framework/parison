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
 * Tests of a view's own history as the shell's undo keys reach it: the labels of its steps come through, and follow
 * the view as it changes them.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { type ReactElement, useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentHistory } from "../../contracts/document.ts";
import type { DocumentStore } from "../../contracts/host.ts";
import type { DocumentViewDefinition } from "../../contracts/module.ts";
import { documentType } from "../../define/define.ts";
import { useViewScope } from "../../host/bridge-helpers.ts";
import { renderView } from "../../testing/renderView.ts";
import { historyToUse, useHistorySource } from "./historySource.ts";

afterEach(() => {
  cleanup();
});

/** The canvas type. */
const CANVAS = documentType<{ readonly strokes: number }>("acme.paint", "canvas");

/** What the test reads from the mounted view. */
const seen: { store: DocumentStore | null; setLabel: ((label: string) => void) | null } = { store: null, setLabel: null };

/**
 * A canvas view whose own history has one labeled step to undo.
 *
 * @returns nothing visible
 */
function CanvasView(): ReactElement {
  const { scope } = useViewScope("test");
  const [label, setLabel] = useState("Paint stroke");
  useEffect(() => {
    seen.store = scope.store;
    seen.setLabel = setLabel;
  }, [scope.store]);
  useHistorySource({ canUndo: true, canRedo: true, undoLabel: label, redoLabel: "Erase", undo: () => undefined, redo: () => undefined });
  return <p>canvas</p>;
}

/** The view definition. */
const canvasView: DocumentViewDefinition<{ readonly strokes: number }> = { id: "canvas", documentType: CANVAS, load: async () => CanvasView };

/** The store's own history, which has nothing to undo. */
const OWN: DocumentHistory = { canUndo: false, canRedo: false, undoLabel: "Typed", redoLabel: null, undo: () => undefined, redo: () => undefined };

describe("a view's own history", () => {
  test("hands the labels of its steps to the shell's undo keys, and follows the view when they change", async () => {
    await renderView(canvasView, { content: { strokes: 0 } });
    const store = seen.store;
    if (store === null) {
      throw new Error("the view did not mount");
    }
    expect(historyToUse(store, OWN, false).undoLabel).toBe("Paint stroke");
    expect(historyToUse(store, OWN, true).redoLabel).toBe("Erase");

    await act(async () => seen.setLabel?.("Fill region"));
    expect(historyToUse(store, OWN, false).undoLabel).toBe("Fill region");
  });
});
