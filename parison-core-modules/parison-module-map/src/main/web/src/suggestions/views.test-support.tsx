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
 * What the map view's suggestion tests share: a view whose renderers report their overlays, a host with the fixture's
 * tileset image, and ready-made suggestions on the fixture's ground layer.
 *
 * @packageDocumentation
 */

import { cellsSuggestionFixture, createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import type { Suggestion } from "@parison/module-sdk";
import type { ReactElement } from "react";

import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { MapRenderer } from "../render/renderer.ts";
import { fakeContext, fakeSurfaces } from "../render/fake.test-support.ts";
import { StageEnvironmentContext } from "../view/context.ts";
import type { StageEnvironment } from "../view/canvas/stage.ts";
import { MAP_CONTENT, SHEET } from "../view/fixture.test-support.ts";
import { MapView } from "../view/MapView.tsx";
import { GHOST_OVERLAY_PREFIX } from "./ghostOverlay.ts";

/** The overlays on the renderers of the views made so far, by id, while they are on. */
export const live = new Set<string>();

/**
 * Returns a stage environment with fake canvases whose renderers report the overlays they hold.
 *
 * @returns the environment
 */
export function watchedStage(): StageEnvironment {
  const size = { width: 320, height: 240 };
  const { context } = fakeContext("view", size.width, size.height);
  return {
    renderer: (options) => {
      const renderer = new MapRenderer({ ...options, surfaces: fakeSurfaces(), baking: "main" });
      const add = renderer.addOverlay.bind(renderer);
      renderer.addOverlay = (overlay) => {
        const remove = add(overlay);
        live.add(overlay.id);
        return () => {
          live.delete(overlay.id);
          remove();
        };
      };
      return renderer;
    },
    context: () => context,
    frame: (callback) => setTimeout(callback, 0) as unknown as number,
    cancel: (handle) => clearTimeout(handle),
    measure: () => size,
  };
}

/**
 * The map view with watched fake canvases.
 *
 * @returns the view
 */
export function TestedMap(): ReactElement {
  return (
    <StageEnvironmentContext value={watchedStage()}>
      <MapView />
    </StageEnvironmentContext>
  );
}

/** A rendered map view. */
export type View = Awaited<ReturnType<typeof renderView>>;

/**
 * Renders the map view, or opens a map of the host again as a reload does, with the layers panel open.
 *
 * @param host - the host
 * @param reopen - the map to open again, or `undefined` for a new one
 * @returns the rendered view
 */
export async function renderMap(host: FakeHost, reopen?: string): Promise<View> {
  const view = await renderView(TestedMap, { documentType: MAP, content: MAP_CONTENT, parted: true, module: definition, host, ...(reopen === undefined ? {} : { reopen }) });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  await view.user.click(view.getByRole("tab", { name: "Layers" }));
  return view;
}

/**
 * Returns a new host with the fixture's tileset image.
 *
 * @returns the host
 */
export function newHost(): FakeHost {
  return createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
}

/**
 * Makes an open suggestion of two cells of the ground.
 *
 * @param documentId - the map
 * @param id - the suggestion's id
 * @param chunkX - the chunk's column
 * @returns the suggestion
 */
export function groundSuggestion(documentId: string, id: string, chunkX = 0): Suggestion {
  return cellsSuggestionFixture(
    { layer: "ground", chunkX, chunkY: 0 },
    [
      { x: 4, y: 4, base: 0, value: 2 },
      { x: 5, y: 4, base: 0, value: 2 },
    ],
    { id, documentId, callId: `call-${id}` },
  );
}

/**
 * Returns the switch of suggestions in the layers panel.
 *
 * @param view - the view
 * @returns the button, or `null` while there are none
 */
export function toggleOf(view: View): HTMLButtonElement | null {
  return view.container.ownerDocument.querySelector<HTMLButtonElement>("[data-suggestions-toggle]");
}

/**
 * Returns whether a layer's eye says it shows.
 *
 * @param view - the view
 * @param name - the layer's name
 * @returns `true` when it shows
 */
export function shows(view: View, name: string): boolean {
  return view.getByRole("button", { name: `${name} visible` }).getAttribute("aria-pressed") === "true";
}

/** The ghost overlay of the ground. */
export const GROUND_GHOSTS = `${GHOST_OVERLAY_PREFIX}ground`;

