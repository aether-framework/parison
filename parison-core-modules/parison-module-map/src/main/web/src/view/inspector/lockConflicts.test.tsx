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
 * Tests of the map's held changes of its own settings against the SDK's fake host: a lock of a layer someone removed
 * meanwhile is held in the layers panel instead of bringing the layer back or vanishing, and decided there.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { MapView } from "../MapView.tsx";

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView>>;

/** A layer of the stored head, as far as the test reads it. */
interface StoredLayer {
  readonly id: string;
  readonly locked?: boolean;
  readonly layers?: readonly StoredLayer[];
}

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
 * Renders the map.
 *
 * @returns the view
 */
async function renderMap(): Promise<View> {
  const view = await renderView(TestedMap, { documentType: MAP, content: MAP_CONTENT, parted: true, module: definition, host: createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }) });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  return view;
}

/**
 * Returns the layers of the stored head.
 *
 * @param view - the view
 * @returns the layers
 */
function storedLayers(view: View): readonly StoredLayer[] {
  return (view.host.server.get(view.documentId)?.content as { readonly head: { readonly layers: readonly StoredLayer[] } }).head.layers;
}

/**
 * Returns the stored Ground layer.
 *
 * @param view - the view
 * @returns the layer, or `undefined` when it is gone
 */
function groundOf(view: View): StoredLayer | undefined {
  for (const layer of storedLayers(view)) {
    const inner = (layer.layers ?? []).find((each) => each.id === "ground");
    if (layer.id === "ground" || inner !== undefined) {
      return layer.id === "ground" ? layer : inner;
    }
  }
  return undefined;
}

/**
 * Changes the Ground layer of a head.
 *
 * @param head - the head
 * @param change - the change of the layer
 * @returns the new head
 */
function withGround(head: unknown, change: (layer: StoredLayer) => StoredLayer): unknown {
  const record = head as { readonly layers: readonly StoredLayer[] };
  return { ...record, layers: record.layers.map((layer) => (layer.id === "ground" ? change(layer) : { ...layer, ...(layer.layers === undefined ? {} : { layers: layer.layers.map((inner) => (inner.id === "ground" ? change(inner) : inner)) }) })) };
}

/**
 * Removes the Ground layer from a head.
 *
 * @param head - the head
 * @returns the new head
 */
function withoutGround(head: unknown): unknown {
  const record = head as { readonly layers: readonly StoredLayer[] };
  return { ...record, layers: record.layers.map((layer) => ({ ...layer, ...(layer.layers === undefined ? {} : { layers: layer.layers.filter((inner) => inner.id !== "ground") }) })) };
}

describe("held changes of a map's settings", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  /**
   * Locks Ground as this person and lets Ada unlock it again as a decision against that lock.
   *
   * @param view - the view
   * @returns the toast that tells this person
   */
  async function lockAndLetAdaDecide(view: View): Promise<{ readonly message: string; readonly action?: { readonly label: string; run(): void } } | undefined> {
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const row = view.getByRole("treeitem", { name: /^Ground/ });
    if (row.getAttribute("aria-selected") !== "true") {
      await view.user.click(row);
    }
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    expect(groundOf(view)?.locked).toBe(true);
    view.host.server.editPart(view.documentId, "@head", (head) => withGround(head, (layer) => ({ ...layer, locked: false })), { username: "ada", displayName: "Ada" }, "keep_ada-1");
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(1000);
    }
    return waitFor(() => {
      const toast = view.host.toasts.find((each) => each.message === "Ada unlocked Ground, which you had locked.");
      expect(toast).toBeDefined();
      return toast;
    });
  }

  test("a lock another person's decision undid is said, and Undo locks the layer again", async () => {
    const view = await renderMap();
    const told = await lockAndLetAdaDecide(view);
    expect(told?.action?.label).toBe("Undo");
    told?.action?.run();
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    expect(groundOf(view)?.locked).toBe(true);
  });

  test("the Undo after a third change is held, not forced: a layer removed meanwhile does not come back", async () => {
    const view = await renderMap();
    const told = await lockAndLetAdaDecide(view);
    view.host.server.editPart(view.documentId, "@head", (head) => withoutGround(head), { username: "cleo", displayName: "Cleo" });
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(1000);
    }
    told?.action?.run();
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    expect(groundOf(view), "Cleo's removal stands").toBeUndefined();
    expect(await view.findByRole("region", { name: "Map changes waiting for your decision" })).toBeTruthy();
  });

  test("an ordinary change of the head by someone else tells nobody", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const row = view.getByRole("treeitem", { name: /^Ground/ });
    if (row.getAttribute("aria-selected") !== "true") {
      await view.user.click(row);
    }
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    view.host.server.editPart(view.documentId, "@head", (head) => withGround(head, (layer) => ({ ...layer, locked: false })), { username: "ada", displayName: "Ada" });
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(1000);
    }
    expect(view.host.toasts.some((each) => each.message.startsWith("Ada"))).toBe(false);
  });

  test("a lock of a layer someone removed meanwhile is held, not saved, and taking theirs ends it", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const row = view.getByRole("treeitem", { name: /^Ground/ });
    if (row.getAttribute("aria-selected") !== "true") {
      await view.user.click(row);
    }
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    // Someone else's save of the head removes Ground before this person's lock is saved.
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => ({ ...layer, layers: layer.layers?.filter((inner) => inner.id !== "ground") })) };
    });
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    const groundAt = (): boolean => storedLayers(view).some((layer) => layer.id === "ground" || (layer.layers ?? []).some((inner) => inner.id === "ground"));
    expect(groundAt(), "the lock never brings back a layer someone removed").toBe(false);
    const list = await view.findByRole("region", { name: "Map changes waiting for your decision" });
    // The held change names the layer and what happened to it, now that layers are deleted in the map itself.
    expect(within(list).getByText("You changed Ground, but someone deleted it meanwhile, so it stays deleted for now.")).toBeTruthy();
    await view.user.click(within(list).getByRole("button", { name: "Take theirs" }));
    await waitFor(() => expect(view.queryByRole("region", { name: "Map changes waiting for your decision" })).toBeNull());
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(1000);
    }
    expect(groundAt()).toBe(false);
  });
});
