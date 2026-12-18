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
 * Tests of the story's graph on the screen: what a person finds before there is anything to connect, the way into a
 * moment, filters, the same story in words, and what happens without the modules that name people and flags.
 *
 * @packageDocumentation
 */

import { defineModule } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import type { PointJson, StoryJson } from "../api.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { messages } from "../messages.ts";
import { preferences } from "../preferences.ts";
import { POINT_DOCUMENT, STORY_DOCUMENT } from "../service/documents.ts";

import { StoryGraph } from "./StoryGraph.tsx";

/** The story module with the graph in its view of the story. */
const definition = defineModule({ id: "core.story", messages, preferences, views: [{ id: "story", documentType: STORY_DOCUMENT, load: async () => StoryGraph }] });

/** A story with three threads, the last without a moment. */
const STORY: StoryJson = { ...EMPTY_STORY, threads: [{ id: "light", name: "The light", color: "ochre", question: "" }, { id: "stranger", name: "The stranger", color: "sky", question: "" }, { id: "idle", name: "The boat", color: "teal", question: "" }] };

beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(900);
  vi.spyOn(HTMLElement.prototype, "clientHeight", "get").mockReturnValue(600);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/**
 * Opens the graph.
 *
 * @param points - the moments, in order
 * @param options - the language and what else differs
 * @returns the rendered view and what it opened
 */
async function open(points: readonly Partial<PointJson>[], options: Partial<RenderViewOptions<unknown>> = {}) {
  const host: FakeHost = options.host ?? createFakeHost();
  points.forEach((point, index) => host.server.add({ id: `p${String(index)}`, module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: point.title ?? "", content: { ...EMPTY_POINT, rank: String.fromCharCode(65 + index), ...point } }));
  const opened = vi.spyOn(host, "openDocument");
  const [storyView] = definition.views;
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  const view = await renderView(storyView, { content: STORY, module: definition, host, ...options });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  return { ...view, opened };
}

/**
 * Reads the transform the picture has now.
 *
 * @param view - the rendered view, with the element it is drawn in
 * @returns the CSS transform; empty before the picture is placed
 */
function camera(view: { readonly container: HTMLElement }): string {
  return view.container.querySelector<HTMLElement>("[class*=origin-top-left]")?.style.transform ?? "";
}

/** Three moments: the light twice, the stranger once, and one that stands alone. */
const THREE: readonly Partial<PointJson>[] = [
  { title: "The lamp goes out", threads: [{ id: "light" }], people: [{ id: "e1", character: { character: { document: "juno" } } }] },
  { title: "Someone knocks", threads: [{ id: "stranger" }, { id: "light" }] },
  { title: "The sea is gone" },
];

/** The character the moments name. */
const JUNO = { id: "juno", module: "core.npc", type: "character", name: "Juno", content: {} };

describe("the graph of a story", () => {
  test("with no moment it says what will be here", async () => {
    const view = await open([]);
    expect(view.getByRole("heading", { name: "Nothing happens in your story yet" })).toBeTruthy();
    expect(view.getByText(/As soon as you have written down two moments/)).toBeTruthy();
    expect(view.queryByRole("button")).toBeNull();
  });

  test("with one moment it says what will be here and opens that moment", async () => {
    const view = await open([{ title: "" }]);
    await view.user.click(view.getByRole("button", { name: "Open “A moment without words yet”" }));
    expect(view.opened).toHaveBeenLastCalledWith("p0", null);
  });

  test("a click or Enter opens the moment", async () => {
    const view = await open(THREE);
    await view.user.click(view.getByRole("button", { name: /^Someone knocks/ }));
    expect(view.opened).toHaveBeenLastCalledWith("p1", null);
    view.getByRole("button", { name: /^The sea is gone/ }).focus();
    await view.user.keyboard("{Enter}");
    expect(view.opened).toHaveBeenLastCalledWith("p2", null);
  });

  test("a thread narrows the graph, the count says so, and one click shows all again", async () => {
    const view = await open(THREE);
    expect(view.getByText("3 moments")).toBeTruthy();
    expect(view.getByText("The thread “The boat” has no moment yet.")).toBeTruthy();
    await view.user.click(view.getByRole("combobox", { name: "Thread" }));
    await view.user.click(view.getByRole("option", { name: "The light" }));
    expect(view.getByText("2 of 3 moments")).toBeTruthy();
    expect(view.queryByRole("button", { name: /^The sea is gone/ })).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Show all" }));
    expect(view.getByRole("button", { name: /^The sea is gone/ })).toBeTruthy();
  });

  test("the list names the same moments and says how they follow each other, and the choice is remembered", async () => {
    const view = await open(THREE);
    await view.user.click(view.getByRole("button", { name: "List" }));
    const list = view.getByRole("region", { name: "How the story hangs together" });
    expect(list.textContent).toContain("then Someone knocks (The light)");
    for (const title of ["The lamp goes out", "Someone knocks", "The sea is gone"]) expect(view.getByRole("button", { name: new RegExp(`^${title}`) })).toBeTruthy();
    expect(view.getByRole("button", { name: "List" }).getAttribute("aria-pressed")).toBe("true");
  });

  test("the rows can be people once someone is in a moment", async () => {
    const npc = defineModule({ id: "core.npc", views: [] });
    const view = await open(THREE, { host: createFakeHost({ modules: [definition, npc] }), projectWork: [JUNO] });
    expect(view.getByRole("button", { name: /^The lamp goes out.*Juno/ })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "People" }));
    expect(view.getByText("Nobody in it yet")).toBeTruthy();
    cleanup();
    const alone = await open([{ title: "One" }, { title: "Two" }]);
    expect(alone.queryByRole("button", { name: "People" })).toBeNull();
  });

  test("without Characters the moments stay and say why a name is missing", async () => {
    const view = await open(THREE);
    expect(view.getByRole("button", { name: /^The lamp goes out.*Someone, while Characters is off/ })).toBeTruthy();
  });

  test.each([["de", "Wie die Geschichte zusammenhängt", "3 Momente"], ["ja", "物語のつながり", "出来事3件"]] as const)("it speaks %s", async (language, label, count) => {
    const view = await open(THREE, { language });
    expect(view.getByRole("region", { name: label })).toBeTruthy();
    expect(view.getByText(count)).toBeTruthy();
  });

  test("a moment a colleague adds keeps the picture on screen instead of a loading sign", async () => {
    const host = createFakeHost();
    const view = await open(THREE, { host });
    const node = view.getByRole("button", { name: /^The lamp goes out/ });
    host.server.add({ id: "p9", module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: "A late arrival", content: { ...EMPTY_POINT, rank: "Z", title: "A late arrival" } });
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    expect(view.getByText("4 moments")).toBeTruthy();
    expect(view.getByRole("button", { name: /^The lamp goes out/ })).toBe(node);
  });

  test("a moment that is gone is gone from the picture although a colleague's new moment is still being read", async () => {
    const host = createFakeHost();
    const view = await open(THREE, { host });
    expect(view.getByText("3 moments")).toBeTruthy();
    const release = host.server.hold("read");
    host.server.add({ id: "p9", module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: "A late arrival", content: { ...EMPTY_POINT, rank: "Z", title: "A late arrival" } });
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    host.server.remove("p1");
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    expect(view.queryByRole("button", { name: /^Someone knocks/ })).toBeNull();
    release();
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    expect(view.getByText("3 moments")).toBeTruthy();
  });

  test("a moment in several threads shows them as dots with names, the rest as a count, and says all of them in its name", async () => {
    const view = await open([
      { title: "A", threads: [{ id: "light" }] },
      { title: "B", threads: [{ id: "stranger" }, { id: "light" }, { id: "idle" }] },
      { title: "C", threads: [{ id: "stranger" }] },
    ]);
    const card = view.getByRole("button", { name: /^B\./ });
    expect(card.getAttribute("aria-label")).toBe("B. Threads: The stranger, The light, The boat");
    expect(within(card).getByText("The stranger")).toBeTruthy();
    expect(within(card).getByText("The light")).toBeTruthy();
    expect(within(card).queryByText("The boat")).toBeNull();
    expect(within(card).getByText("+1")).toBeTruthy();
    expect(view.getByRole("button", { name: "A" }).textContent).toBe("A");
    expect(view.queryByText("In no thread yet")).toBeNull();
  });


  test("a long story opens at a size titles can be read at, from its beginning; a colleague's moment does not move it", async () => {
    const host = createFakeHost();
    const view = await open(Array.from({ length: 12 }, (_unused, index) => ({ title: `Moment ${String(index)}`, threads: [{ id: "light" }] })), { host });
    await vi.waitFor(() => expect(camera(view)).toMatch(/^translate\(16px/), patience(1_000));
    expect(camera(view)).toContain("scale(0.8)");
    const before = camera(view);
    host.server.add({ id: "p99", module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: "Late", content: { ...EMPTY_POINT, rank: "0", title: "Late" } });
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    await vi.waitFor(() => expect(view.getByText("13 moments")).toBeTruthy(), patience(1_000));
    expect(camera(view)).toBe(before);
  });

  test("a picture the person zoomed is where they left it after a reload, and is not reset by a colleague's moment", async () => {
    const host = createFakeHost();
    const first = await open(THREE, { host });
    await vi.waitFor(() => expect(camera(first)).toMatch(/^translate/), patience(1_000));
    await first.user.click(first.getByRole("button", { name: "Zoom in" }));
    await vi.waitFor(() => expect(camera(first)).toContain("scale(1.25)"), patience(1_000));
    const left = camera(first);
    first.unmount();
    const [storyView] = definition.views;
    if (storyView === undefined) throw new Error("the module declares no view of the story");
    const again = await renderView(storyView, { content: STORY, module: definition, host, reopen: first.documentId });
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    await vi.waitFor(() => expect(camera(again)).toBe(left), patience(1_000));
    host.server.add({ id: "p9", module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: "Late", content: { ...EMPTY_POINT, rank: "0", title: "Late" } });
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    expect(camera(again)).toBe(left);
  });

  test.each([["de", "Die Hüterin des alten Leuchtfeuers an der nördlichen Küste"], ["ja", "北の海岸にある古い灯台を守り続けるひとりの灯台守の長い物語"]] as const)("a very long thread name in %s keeps its room above the first card and is cut with an ellipsis", async (language, name) => {
    const story = { ...STORY, threads: [{ id: "light", name, color: "ochre", question: "" }] };
    const view = await open([{ title: "A", threads: [{ id: "light" }] }, { title: "B", threads: [{ id: "light" }] }], { language, content: story });
    await vi.waitFor(() => expect(camera(view)).toMatch(/^translate/), patience(1_000));
    const label = [...view.container.querySelectorAll<HTMLElement>("[data-axis=y]")].find((element) => element.textContent === name);
    expect(label).toBeTruthy();
    await vi.waitFor(() => expect(label?.style.transform).toMatch(/^translate\(8px, [\d.]+px\)$/), patience(1_000));
    const top = Number(/, ([\d.]+)px/.exec(label?.style.transform ?? "")?.[1]);
    const card = view.getByRole("button", { name: "A" });
    const cardTop = Number(/translate\([^,]+, ([\d.-]+)px\) scale\(([\d.]+)\)/.exec(camera(view))?.[1]) + parseFloat(card.style.top) * Number(/scale\(([\d.]+)\)/.exec(camera(view))?.[1]);
    expect(top + 18 + 8).toBeLessThanOrEqual(cardTop + 0.01);
    expect(label?.style.maxWidth).toBe("884px");
    expect(label?.querySelector(".truncate")).toBeTruthy();
  });
});
