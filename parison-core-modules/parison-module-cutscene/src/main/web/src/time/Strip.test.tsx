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
 * Tests of the strip in the scene view against the server's real answer: the keyboard path through the steps, an
 * unknown length never drawn as a number, the ruler moving the preview's one playhead, and a drag that changes the
 * scene once on letting go and not at all after Escape.
 *
 * @packageDocumentation
 */

import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, test } from "vitest";

import TIMELINE from "../../../../test/resources/replay/timeline.json";
import definition from "../index.ts";
import type { SceneContent } from "../scene/document.ts";

/**
 * Makes a step.
 *
 * @param id - its id
 * @param type - the kind's name after `core.cutscene:`
 * @param data - its data
 * @param more - other fields
 * @returns the step
 */
function step(id: string, type: string, data: object = {}, more: object = {}): object {
  return { id, step: { $payload: `core.cutscene:${type}`, version: 1, data }, ...more };
}

/** The scene the server's example answer stands for. */
const SCENE = {
  key: "k",
  cast: [],
  steps: [
    step("free", "walk", { who: "mira" }),
    step("look", "camera"),
    step("pay", "change"),
    step("ring", "sound-start"),
    step("music", "sound-start"),
    step("then", "memory"),
    step("stroll", "walk", { who: "jon" }, { in: { step: "then", outcome: "inside" } }),
    step("ask", "choice", { answers: [{ id: "stay" }, { id: "go" }] }),
    step("stays", "wait", { millis: 250 }, { in: { step: "ask", outcome: "stay" } }),
    step("goes", "line", {}, { in: { step: "ask", outcome: "go" } }),
    step("line", "line"),
    step("hidden", "walk", { who: "bo" }),
    step("never", "wait", { millis: 9_000 }),
    { id: "dance", step: { $payload: "acme.sky:dance", version: 1, data: {} } },
    step("if", "if"),
    step("walk", "walk", { who: "jon" }),
    step("end", "end"),
    step("behind", "camera"),
  ],
} as unknown as SceneContent;

/**
 * Opens the scene, waits for the server's answer and unfolds the strip.
 *
 * @returns the view and the strip's grid
 */
async function open(): Promise<{ readonly scene: () => SceneContent; readonly grid: HTMLElement; readonly cell: (id: string) => HTMLElement }> {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition] });
  host.setAction("core.cutscene.replay", () => TIMELINE);
  const view = await renderView(entry, { content: SCENE, module: definition, host });
  fireEvent.click(await screen.findByRole("button", { name: "Show the timing" }));
  const grid = await screen.findByRole("grid", { name: "Timing" });
  await waitFor(() => expect(grid.querySelector('[data-cell="look"]')?.getAttribute("aria-label")).toContain("0.4 s"), { timeout: patience(5_000) });
  const cell = (id: string): HTMLElement => {
    const found = grid.querySelector<HTMLElement>(`[data-cell="${id}"]`);
    if (found === null) throw new Error(`no cell ${id}`);
    return found;
  };
  return { scene: () => view.content() as SceneContent, grid, cell };
}

beforeEach(() => localStorage.clear());
afterEach(() => cleanup());

test("an unknown length is told in words and never drawn as a number", async () => {
  const { cell } = await open();
  for (const id of ["hidden", "dance", "walk"]) {
    expect(cell(id).querySelector("[data-length]")?.textContent ?? "").not.toMatch(/\d/u);
    expect(cell(id).getAttribute("aria-label")?.replace(/^Step \d+, /u, "")).not.toMatch(/\d/u);
  }
  expect(cell("hidden").getAttribute("aria-label")).toContain("on a map you cannot see");
  expect(cell("look").getAttribute("aria-label")).toContain("0.4 s");
  expect(cell("ask").getAttribute("aria-label")).toContain("Waits for an answer");
  expect(cell("never").getAttribute("aria-label")).toContain("not played on these ways");
});

test("the strip is one tab stop, and the arrows go through the steps in time and the rows", async () => {
  const { grid, cell } = await open();
  expect(grid.querySelectorAll('[tabindex="0"]')).toHaveLength(1);
  cell("free").focus();
  fireEvent.keyDown(cell("free"), { key: "ArrowRight" });
  expect(document.activeElement).toBe(cell("look"));
  expect(cell("look").getAttribute("aria-selected")).toBe("true");
  expect(grid.querySelectorAll('[tabindex="0"]')).toHaveLength(1);
  fireEvent.keyDown(cell("look"), { key: "Home" });
  expect(document.activeElement).toBe(cell("free"));
  fireEvent.keyDown(cell("free"), { key: "ArrowDown" });
  expect(document.activeElement?.getAttribute("data-cell")).not.toBe("free");
});

test("the ruler moves the preview's playhead", async () => {
  await open();
  const ruler = screen.getByRole("slider", { name: "Time in this stretch" });
  expect(ruler.getAttribute("aria-valuenow")).toBe("0");
  fireEvent.keyDown(ruler, { key: "ArrowRight", shiftKey: true });
  expect(ruler.getAttribute("aria-valuenow")).toBe("1000");
  expect(screen.getByText(/^0:01\.0 of/u)).toBeTruthy();
});

test("a drag changes nothing after Escape and the scene once on letting go", async () => {
  const { scene, cell } = await open();
  const before = JSON.stringify(scene());
  const edge = cell("look").querySelector("[data-edge]");
  if (edge === null) throw new Error("no edge");
  fireEvent.pointerDown(edge, { button: 0, clientX: 100 });
  fireEvent.pointerMove(window, { clientX: 160 });
  expect(document.querySelector("[data-drag]")?.textContent).toBe("1.4 s");
  fireEvent.keyDown(window, { key: "Escape" });
  fireEvent.pointerUp(window, { clientX: 160 });
  expect(JSON.stringify(scene())).toBe(before);
  fireEvent.pointerDown(edge, { button: 0, clientX: 100 });
  fireEvent.pointerMove(window, { clientX: 160 });
  fireEvent.pointerUp(window, { clientX: 160 });
  await waitFor(() => expect(scene().steps.find((each) => each.id === "look")).toMatchObject({ length: 1_400 }));
  expect(scene().steps.filter((each) => each.id !== "look")).toEqual(SCENE.steps.filter((each) => each.id !== "look"));
});

test("Alt and an arrow move a step to its next legal place in the list", async () => {
  const { scene, cell } = await open();
  cell("look").focus();
  fireEvent.keyDown(cell("look"), { key: "ArrowRight", altKey: true });
  await waitFor(() => expect(scene().steps.find((each) => each.id === "look")).toMatchObject({ start: { with: "pay" } }));
  expect(document.querySelector("[data-told]")?.textContent).toBe("together with: 3 The game remembers something");
});
