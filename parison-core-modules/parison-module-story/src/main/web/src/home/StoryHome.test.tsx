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
 * Tests of the story's home on the screen: the graph is one of its places, a moment opens from it, and a colleague's
 * change to one moment costs one read of that moment, however many places read the moments.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import definition from "../index.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { POINT_DOCUMENT } from "../service/documents.ts";

beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(900);
  vi.spyOn(HTMLElement.prototype, "clientHeight", "get").mockReturnValue(600);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/**
 * Opens the story with three moments.
 *
 * @returns the rendered view, the host and what it opened
 */
async function open() {
  const host: FakeHost = createFakeHost();
  ["The lamp goes out", "Someone knocks", "The sea is gone"].forEach((title, index) => host.server.add({ id: `p${String(index)}`, module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: title, content: { ...EMPTY_POINT, rank: String.fromCharCode(65 + index), title } }));
  const opened = vi.spyOn(host, "openDocument");
  const [story] = definition.views;
  if (story === undefined) throw new Error("the module declares no view of the story");
  const view = await renderView(story, { content: EMPTY_STORY, module: definition, host });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  return { ...view, host, opened };
}

/**
 * Counts the reads a colleague's change to one moment causes while a place is open.
 *
 * @param place - the name of the place's tab
 * @returns the number of reads
 */
async function readsIn(place: string): Promise<number> {
  const view = await open();
  await view.user.click(view.getByRole("tab", { name: place }));
  for (let round = 0; round < 4; round += 1) await act(() => view.host.clock.advance(0));
  const before = view.host.server.readCount;
  view.host.server.edit("p1", (content) => ({ ...(content as object), title: "Someone knocks twice" }));
  await act(() => view.host.clock.advance(60_000));
  for (let round = 0; round < 4; round += 1) await act(() => view.host.clock.advance(0));
  const count = view.host.server.readCount - before;
  cleanup();
  return count;
}

describe("the home of a story", () => {
  test("the graph is a place of its own, after what happens", async () => {
    const view = await open();
    expect(view.getAllByRole("tab").map((tab) => tab.textContent)).toEqual(["The idea", "Shape", "Characters", "What happens", "Graph", "Threads", "Status", "Example", "Export"]);
  });

  test("a moment opens from the graph", async () => {
    const view = await open();
    await view.user.click(view.getByRole("tab", { name: "Graph" }));
    await view.user.click(view.getByRole("button", { name: /^Someone knocks/ }));
    expect(view.opened).toHaveBeenLastCalledWith("p1", null);
  });

  test("the graph is named in Japanese", async () => {
    const host = createFakeHost();
    const [story] = definition.views;
    if (story === undefined) throw new Error("the module declares no view of the story");
    const view = await renderView(story, { content: EMPTY_STORY, module: definition, host, language: "ja" });
    expect(view.getAllByRole("tab").map((tab) => tab.textContent)).toContain("グラフ");
  });

  test("a colleague's change to one moment costs the graph no read the list does not cost", async () => {
    const list = await readsIn("What happens");
    const graph = await readsIn("Graph");
    expect(list).toBeGreaterThan(0);
    expect(graph).toBe(list);
  });
});
