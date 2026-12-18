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
 * Tests of the ghost layer in the map view: suggestions from the host appear as ghosts over their layer and go when
 * decided, the layers panel counts them and switches them, the switch is remembered per person and never lost to
 * reloads, pans, layer switches or suggestions coming and going, and a map the person may only look at marks its
 * layers read only and refuses painting.
 *
 * @packageDocumentation
 */

import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { GROUND_GHOSTS, groundSuggestion, live, newHost, renderMap, shows, toggleOf } from "./views.test-support.tsx";

/** The seeds of the sequences: 1 to 24 in the long run, the first 3 in the gate. */
const SEEDS = seedRange(1, 24, 3);

describe("the ghost layer in the map view", () => {
  afterEach(() => {
    cleanup();
    live.clear();
  });

  test("ghosts appear for suggestions, count in the panel, turn outdated, and go when decided", async () => {
    const host = newHost();
    const view = await renderMap(host);
    expect(toggleOf(view)).toBeNull();
    act(() => host.suggestions.add(groundSuggestion(view.documentId, "s1")));
    await waitFor(() => expect(live.has(GROUND_GHOSTS)).toBe(true));
    const toggle = toggleOf(view);
    expect(toggle?.getAttribute("aria-pressed")).toBe("true");
    expect(toggle?.textContent).toContain("Hide suggestions");
    expect(toggle?.textContent).toContain("1 suggestion");
    expect(view.container.ownerDocument.querySelector("[data-layer=\"ground\"] [data-layer-suggestions]")?.getAttribute("data-layer-suggestions")).toBe("1");

    act(() => host.suggestions.markStale("s1"));
    await waitFor(() => expect(toggleOf(view)?.textContent).toContain("1 outdated"));
    expect(live.has(GROUND_GHOSTS)).toBe(true);

    act(() => host.suggestions.add({ ...groundSuggestion(view.documentId, "s1"), status: "REJECTED" }));
    await waitFor(() => expect(live.has(GROUND_GHOSTS)).toBe(false));
    expect(toggleOf(view)).toBeNull();

    act(() => host.suggestions.add(groundSuggestion(view.documentId, "s2")));
    await waitFor(() => expect(live.has(GROUND_GHOSTS)).toBe(true));
    act(() => host.suggestions.add({ ...groundSuggestion(view.documentId, "s2"), status: "ACCEPTED" }));
    await waitFor(() => expect(live.has(GROUND_GHOSTS)).toBe(false));
  });

  test("ghosts of another document never show, and hiding the layer hides its ghosts", async () => {
    const host = newHost();
    const view = await renderMap(host);
    act(() => host.suggestions.add(groundSuggestion("00000000-0000-4000-8000-0000000ffff1", "elsewhere")));
    await host.clock.advance(100);
    expect(live.has(GROUND_GHOSTS)).toBe(false);
    act(() => host.suggestions.add(groundSuggestion(view.documentId, "here")));
    await waitFor(() => expect(live.has(GROUND_GHOSTS)).toBe(true));
    // The overlay stays and follows its layer: the renderer leaves it out while the layer is hidden.
    await view.user.click(view.getByRole("button", { name: "Ground visible" }));
    expect(shows(view, "Ground")).toBe(false);
    expect(live.has(GROUND_GHOSTS)).toBe(true);
  });

  test(`toggling suggestions and layers, panning, reloading and suggestions coming and going never lose the remembered view, ${seedsTitle(SEEDS, 24)}`, { timeout: patience(120_000) }, async () => {
    for (const seed of SEEDS) {
      let state = seed * 2_654_435_761 >>> 0;
      const random = (bound: number): number => {
        state = (state * 1_103_515_245 + 12_345) >>> 0;
        return (state >>> 8) % bound;
      };
      const host = newHost();
      let view = await renderMap(host);
      const documentId = view.documentId;
      act(() => host.suggestions.add(groundSuggestion(documentId, `seed${seed}-0`)));
      await waitFor(() => expect(toggleOf(view)).not.toBeNull());
      const model = { suggestions: true, layers: { Places: true, Walkable: true } as Record<string, boolean>, next: 1, open: [`seed${seed}-0`] };
      const steps: string[] = [];
      for (let step = 0; step < 12; step++) {
        // Switching and reloading are the steps that lose a view, so they come most often.
        const action = [0, 0, 1, 2, 3, 3, 4, 5][random(8)];
        if (action === 0) {
          steps.push("toggle suggestions");
          const toggle = toggleOf(view);
          if (toggle !== null) {
            await view.user.click(toggle);
            model.suggestions = !model.suggestions;
          }
        } else if (action === 1) {
          const name = random(2) === 0 ? "Places" : "Walkable";
          steps.push(`toggle ${name}`);
          await view.user.click(view.getByRole("button", { name: `${name} visible` }));
          model.layers[name] = !model.layers[name];
        } else if (action === 2) {
          steps.push("pan");
          fireEvent.wheel(view.getByRole("application"), { deltaX: 40 + random(200), deltaY: random(200), deltaMode: 0 });
          await host.clock.advance(400);
        } else if (action === 3) {
          steps.push("reload");
          await host.clock.advance(1000);
          view.unmount();
          view = await renderMap(host, documentId);
        } else if (action === 4) {
          const id = `seed${seed}-${model.next++}`;
          steps.push(`suggest ${id}`);
          act(() => host.suggestions.add(groundSuggestion(documentId, id, random(2))));
          model.open.push(id);
        } else {
          const id = model.open.shift();
          steps.push(`decide ${String(id)}`);
          if (id !== undefined) {
            act(() => host.suggestions.add({ ...groundSuggestion(documentId, id), status: random(2) === 0 ? "ACCEPTED" : "REJECTED" }));
          }
        }
        const where = `seed ${seed} after ${steps.join(", ")}`;
        await waitFor(() => {
          const toggle = toggleOf(view);
          if (model.open.length === 0) {
            expect(toggle, where).toBeNull();
          } else {
            expect(toggle?.getAttribute("aria-pressed"), where).toBe(String(model.suggestions));
          }
          expect(live.has(GROUND_GHOSTS), where).toBe(model.suggestions && model.open.length > 0);
        });
        expect(shows(view, "Places"), where).toBe(model.layers.Places);
        expect(shows(view, "Walkable"), where).toBe(model.layers.Walkable);
      }
      await host.clock.advance(1000);
      const kept = host.preferences("document", "core.map", documentId).view as { readonly suggestions?: boolean } | undefined;
      // Nothing is kept while nothing was changed; once kept, it is what the person chose.
      expect(kept === undefined || kept === null ? true : kept.suggestions, `seed ${seed} after ${steps.join(", ")}`).toBe(kept === undefined || kept === null ? true : model.suggestions);
      view.unmount();
      live.clear();
    }
  });

  test("a map the person may only look at marks its layers read only, offers no painting, and still shows ghosts", async () => {
    const editable = await renderMap(newHost());
    expect(editable.queryByRole("button", { name: "Stamp brush (B)" })).not.toBeNull();
    expect(editable.container.ownerDocument.querySelector("[data-layer=\"ground\"]")?.textContent).not.toContain("read only");
    editable.unmount();

    const host = newHost();
    host.setEffectiveAccess({ role: "EDITOR", modules: { "core.map": { access: "READ", scopes: {} } } });
    const view = await renderMap(host);
    act(() => host.suggestions.add(groundSuggestion(view.documentId, "s1")));
    await waitFor(() => expect(live.has(GROUND_GHOSTS)).toBe(true));
    const ground = view.container.ownerDocument.querySelector("[data-layer=\"ground\"]");
    expect(ground?.textContent).toContain("read only");
    expect(view.queryByRole("button", { name: "Stamp brush (B)" })).toBeNull();
  });
});
