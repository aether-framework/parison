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
 * Tests of the object search hook against the fake host: no request for a blank query, the pause, the older search
 * aborted by a newer one, the last results kept while loading, layers and the limit, and failures.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, type RenderResult } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { documentType } from "../define/define.ts";
import { renderView } from "../testing/renderView.ts";
import { useObjectSet } from "./hooks.ts";
import { OBJECT_SEARCH_DEBOUNCE_MS, useObjectSearch } from "./useObjectSearch.ts";

/** The whole form of the test map. */
interface MapContent {
  readonly head: Readonly<Record<string, unknown>>;
  readonly parts: Readonly<Record<string, unknown>>;
}

/** The test document type. */
const MAP = documentType<MapContent>("acme.maps", "map");

/** The content: objects in two layers and three buckets, none of them loaded by any view. */
const CONTENT: MapContent = {
  head: {},
  parts: {
    "objects/walls/0,0": { o1: { name: "Gate", x: 1, y: 1 }, o2: { name: "Old Well", x: 2, y: 2 } },
    "objects/walls/4,4": { o3: { name: "Wishing well", x: 2100, y: 2100 } },
    "objects/trees/0,0": { o4: { name: "Oak", properties: { title: "Oak by the well" }, x: 5, y: 5 } },
  },
};

/**
 * A view with a search field over the map's objects.
 *
 * @returns the view
 */
function SearchView(): ReactElement {
  const [query, setQuery] = useState("");
  const [layers, setLayers] = useState<readonly string[] | undefined>(undefined);
  const search = useObjectSearch({ part: "objects", query, ...(layers === undefined ? {} : { layers }), limit: 2 });
  return (
    <div>
      <input aria-label="search" value={query} onChange={(event) => setQuery(event.target.value)} />
      <output aria-label="status">{search.status}</output>
      <output aria-label="query">{search.query}</output>
      <output aria-label="results">{search.results.map((result) => `${result.layer}:${result.id}:${String(result.name)}`).join(" ")}</output>
      <output aria-label="truncated">{String(search.truncated)}</output>
      <output aria-label="version">{String(search.version)}</output>
      <output aria-label="skipped">{String(search.skipped)}</output>
      <button type="button" onClick={() => setLayers(["walls"])}>
        Walls
      </button>
    </div>
  );
}

/**
 * The search view with a live object layer, whose model hears of changes to stored objects.
 *
 * @returns the view
 */
function LiveSearchView(): ReactElement {
  useObjectSet({ part: "objects", layer: "walls", viewport: null });
  return <SearchView />;
}

afterEach(cleanup);

/**
 * Types a query into the test view's search field.
 *
 * @param view - the rendered view
 * @param query - the new query
 */
function search(view: RenderResult, query: string): void {
  act(() => {
    fireEvent.change(view.getByLabelText("search"), { target: { value: query } });
  });
}

describe("useObjectSearch", () => {
  test("is idle without a request for an empty or blank query", async () => {
    const view = await renderView(SearchView, { documentType: MAP, content: CONTENT, parted: true });
    search(view, "   ");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS * 2);
    expect(view.getByLabelText("status").textContent).toBe("idle");
    expect(view.getByLabelText("results").textContent).toBe("");
    expect(view.host.server.searches).toEqual([]);
  });

  test("waits for the pause, then searches every stored bucket, with the limit and truncated", async () => {
    const view = await renderView(SearchView, { documentType: MAP, content: CONTENT, parted: true });
    search(view, " well ");
    expect(view.getByLabelText("status").textContent).toBe("loading");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS - 1);
    expect(view.host.server.searches).toEqual([]);
    await view.host.clock.advance(1);
    await view.findByText("ready");
    expect(view.host.server.searches).toEqual([{ documentId: view.documentId, request: { kind: "objects", query: "well", limit: 2 } }]);
    expect(view.getByLabelText("results").textContent).toBe("trees:o4:Oak walls:o2:Old Well");
    expect(view.getByLabelText("truncated").textContent).toBe("true");
    expect(view.getByLabelText("query").textContent).toBe("well");
    expect(view.getByLabelText("skipped").textContent).toBe("0");
  });

  test("finds what it can read and tells how many buckets it could not", async () => {
    const broken: MapContent = { head: {}, parts: { ...CONTENT.parts, "objects/walls/9,9": "not a bucket" } };
    const view = await renderView(SearchView, { documentType: MAP, content: broken, parted: true });
    search(view, "gate");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    await view.findByText("ready");
    expect(view.getByLabelText("results").textContent).toBe("walls:o1:Gate");
    expect(view.getByLabelText("skipped").textContent).toBe("1");
  });

  test("keeps the last results while a newer query loads, and searches only the named layers", async () => {
    const view = await renderView(SearchView, { documentType: MAP, content: CONTENT, parted: true });
    search(view, "well");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    await view.findByText("ready");
    act(() => view.getByRole("button", { name: "Walls" }).click());
    expect(view.getByLabelText("status").textContent).toBe("loading");
    expect(view.getByLabelText("results").textContent).toBe("trees:o4:Oak walls:o2:Old Well");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    await view.findByText("ready");
    expect(view.getByLabelText("results").textContent).toBe("walls:o2:Old Well walls:o3:Wishing well");
    expect(view.getByLabelText("truncated").textContent).toBe("false");
    search(view, "");
    expect(view.getByLabelText("status").textContent).toBe("idle");
    expect(view.getByLabelText("results").textContent).toBe("");
    search(view, "gate");
    expect(view.getByLabelText("results").textContent).toBe("");
  });

  test("a newer query aborts the search still running, whose answer is never shown", async () => {
    const view = await renderView(SearchView, { documentType: MAP, content: CONTENT, parted: true });
    const release = view.host.server.hold("parts");
    search(view, "gate");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    expect(view.host.server.searches).toHaveLength(1);
    search(view, "oak");
    release();
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    await view.findByText("ready");
    expect(view.getByLabelText("results").textContent).toBe("trees:o4:Oak");
    expect(view.host.server.searches.map((search) => search.request.query)).toEqual(["gate", "oak"]);
  });

  test("a refused search is failed", async () => {
    const view = await renderView(SearchView, { documentType: MAP, content: CONTENT, parted: true });
    view.host.server.failNext("parts", { problem: "rejected", message: "no object kind" });
    search(view, "gate");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    await view.findByText("failed");
  });

  test("answers the document version and searches again when the live layers hear of a change", async () => {
    const view = await renderView(LiveSearchView, { documentType: MAP, content: CONTENT, parted: true });
    search(view, "gate");
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);
    await view.findByText("ready");
    expect(view.getByLabelText("results").textContent).toBe("walls:o1:Gate");
    const before = Number(view.getByLabelText("version").textContent);
    expect(view.getByLabelText("version").textContent).not.toBe("null");

    act(() => {
      view.host.server.editPart(view.documentId, "objects/walls/0,0", (bucket) => ({
        ...(bucket as Record<string, unknown>),
        o1: { name: "Gatehouse", type: "door", x: 1, y: 1 },
      }));
    });
    await view.host.clock.advance(OBJECT_SEARCH_DEBOUNCE_MS);

    await view.findByText("walls:o1:Gatehouse");
    expect(view.getByLabelText("status").textContent).toBe("ready");
    expect(Number(view.getByLabelText("version").textContent)).toBeGreaterThan(before);
    expect(view.host.server.searches).toHaveLength(2);
  });

  test("throws outside a module view", () => {
    /**
     * Calls the hook where no view is.
     *
     * @returns nothing
     */
    function Outside(): ReactElement {
      useObjectSearch({ part: "objects", query: "x" });
      return <p />;
    }
    expect(() => render(<Outside />)).toThrow(/useObjectSearch/);
  });
});
