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
 * Tests the example entry: nothing is copied before the person asks, a reader cannot ask, and asking again after a
 * lost answer copies once.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { cleanup, within } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";

import definition from "../index.ts";
import type { SceneContent } from "../scene/document.ts";

import { EXAMPLE_WORDS, inLanguage } from "./example.ts";

/** A scene with no step, which is where the example is offered. */
const EMPTY = { key: "k", cast: [], steps: [] } as unknown as SceneContent;

/** The calls the server received, by action id and input. */
const calls: { readonly action: string; readonly input: unknown }[] = [];

/** Whether the copy action should fail the next time with an answer that never came. */
let lose = false;

/** Whether keeping the words should fail the next time. */
let loseWords = false;

/** Whether the copy answers that an earlier try with the same mark made the scene already. */
let copiedBefore = false;

afterEach(() => {
  cleanup();
  calls.length = 0;
  lose = false;
  loseWords = false;
  copiedBefore = false;
});

/**
 * Opens an empty scene with the example's actions answered.
 *
 * @param role - what the person may do
 * @returns the view and the host
 */
async function open(role?: "VIEWER") {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host: FakeHost = createFakeHost({ modules: [definition], ...(role === undefined ? {} : { role }), user: { username: "person" } });
  host.setAction("core.cutscene.copy_example", (input) => {
    calls.push({ action: "copy", input });
    if (lose) {
      lose = false;
      throw new Error("The answer got lost.");
    }
    return { scene: "s1", added: !copiedBefore };
  });
  host.setAction("core.cutscene.example_texts", (input) => {
    calls.push({ action: "fill", input });
    if (loseWords) {
      loseWords = false;
      throw new Error("The words got lost.");
    }
    return { texts: EXAMPLE_WORDS.steps.length };
  });
  const view = await renderView(entry, { content: EMPTY, module: definition, host });
  await view.user.click(view.getByRole("button", { name: "See an example scene" }));
  return view;
}

test("the example is read before anything is copied, and reading copies nothing", async () => {
  const view = await open();
  expect(view.getByRole("dialog")).toBeTruthy();
  expect(view.getAllByRole("listitem").length).toBeGreaterThanOrEqual(EXAMPLE_WORDS.steps.length);
  expect(calls).toEqual([]);
});

test("a reader sees the example and gets no copy button", async () => {
  const view = await open("VIEWER");
  expect(view.getByText(/Only people who may edit this project can copy it/)).toBeTruthy();
  expect(view.queryByRole("button", { name: "Copy the example" })).toBeNull();
});

test("a copy makes one scene and keeps its words", async () => {
  const view = await open();
  await view.user.click(view.getByRole("button", { name: "Copy the example" }));
  expect(calls.map((call) => call.action)).toEqual(["copy", "fill"]);
  expect(calls[1]?.input).toEqual({ scene: "s1" });
  expect(view.getByRole("status").textContent).toContain("The example is in your project.");
});

test("once copied, the dialog leads to the scene and offers no second copy", async () => {
  const view = await open();
  await view.user.click(view.getByRole("button", { name: "Copy the example" }));
  expect(view.queryByRole("button", { name: "Copy the example" })).toBeNull();
  expect(view.getByRole("button", { name: "Open the scene" })).toBeTruthy();
  expect(calls.map((call) => call.action)).toEqual(["copy", "fill"]);
});

test("each line names who says it apart from the words, without a colon between them", async () => {
  const view = await open();
  const first = view.getAllByRole("listitem")[0];
  expect(first?.textContent).toBe("Example: MiraDid you see the lights out on the water?");
  expect(within(first as HTMLElement).getByText("Example: Mira").tagName).toBe("SPAN");
});

test("the dialog says what a copy adds before anything is copied", async () => {
  const view = await open();
  expect(view.getByText(/a small map of the pier it plays on, and Mira and Tom as characters/)).toBeTruthy();
});

test("words that failed are kept on the next try without a second copy", async () => {
  const view = await open();
  loseWords = true;
  await view.user.click(view.getByRole("button", { name: "Copy the example" }));
  expect(view.getByRole("status").textContent).toContain("its words are not yet");
  await view.user.click(view.getByRole("button", { name: "Try again" }));
  expect(calls.map((call) => call.action)).toEqual(["copy", "fill", "fill"]);
  expect(view.getByRole("status").textContent).toContain("The example is in your project.");
});

test("a copy made by an earlier try still gets its words", async () => {
  const view = await open();
  copiedBefore = true;
  await view.user.click(view.getByRole("button", { name: "Copy the example" }));
  expect(calls.map((call) => call.action)).toEqual(["copy", "fill"]);
  expect(view.getByRole("status").textContent).toContain("The example is in your project.");
});

test("asking again after a lost answer sends the same mark", async () => {
  const view = await open();
  lose = true;
  await view.user.click(view.getByRole("button", { name: "Copy the example" }));
  expect(view.getByRole("status").textContent).toContain("The answer got lost.");
  await view.user.click(view.getByRole("button", { name: "Try again" }));
  const copies = calls.filter((call) => call.action === "copy").map((call) => (call.input as { attempt: string }).attempt);
  expect(copies).toHaveLength(2);
  expect(copies[0]).toBe(copies[1]);
});

test("the words come in three languages and fall back to English", () => {
  for (const step of EXAMPLE_WORDS.steps) expect(Object.keys(step.says).sort()).toEqual(["de", "en", "ja"]);
  expect(inLanguage(EXAMPLE_WORDS.scene, "fr-CA")).toBe(EXAMPLE_WORDS.scene["en"]);
  expect(inLanguage(EXAMPLE_WORDS.scene, "ja-JP")).toBe(EXAMPLE_WORDS.scene["ja"]);
});
