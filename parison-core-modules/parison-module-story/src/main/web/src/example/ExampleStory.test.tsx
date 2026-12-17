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
 * Tests of the example story: nothing is made before the person copies it, every copy makes a new set of moments in
 * the right parts after the person's own, a lost answer is tried again without a second set, and who may only read
 * cannot copy it.
 *
 * @packageDocumentation
 */

import type { ProjectRole } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { StoryJson } from "../api.ts";
import { shapeOf } from "../catalog.ts";
import definition from "../index.ts";
import { compareRanks } from "../model/rank.ts";
import { EMPTY_STORY, chooseShape } from "../model/story.ts";
import { addPoint, playPointActions, storedPoints } from "../testing/pointActions.ts";

import { EXAMPLE_MOMENTS } from "./example.ts";

afterEach(cleanup);

/**
 * Gives a story the backbone shape, with slot ids that differ from the keys of the parts.
 *
 * @returns the story
 */
function backbone(): StoryJson {
  const shape = shapeOf("spine");
  if (shape === null) throw new Error("There is no backbone shape.");
  let next = 0;
  return chooseShape(EMPTY_STORY, shape, () => `slot-${String((next += 1))}`);
}

/**
 * Opens the example of a story.
 *
 * @param content - the story
 * @param options - the language, the role and what is on the server before
 * @returns the view, its host and its trouble switches
 */
async function open(content: StoryJson, { language = "en", role = "EDITOR" as ProjectRole, fill = (host: FakeHost): void => void host } = {}) {
  const host = createFakeHost();
  fill(host);
  const trouble = playPointActions(host);
  const [story] = definition.views;
  if (story === undefined) throw new Error("the module declares no view of the story");
  const view = await renderView(story, { content, module: definition, host, language, role });
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  };
  await settle();
  await view.user.click(view.getByRole("tab", { name: { en: "Example", de: "Beispiel", ja: "見本" }[language] }));
  return { ...view, host, trouble, settle };
}

describe("the example story", () => {
  test("can be read in full and makes nothing before the person copies it", async () => {
    const view = await open(backbone());

    expect(view.getByRole("heading", { name: "What can a finished story look like?" })).toBeTruthy();
    expect(view.getAllByRole("listitem")).toHaveLength(EXAMPLE_MOMENTS.length);
    expect(view.getByText("A dead cable sends a signal")).toBeTruthy();
    expect(view.getByText(/starts sending a signal/)).toBeTruthy();
    expect(storedPoints(view.host)).toEqual([]);
  });

  test("copying twice makes two sets with their own ids, after the person's moments and in the parts of the same key", async () => {
    const story = backbone();
    const view = await open(story, { fill: (host) => addPoint(host, "mine", { title: "My own", rank: "V" }) });

    await view.user.click(view.getByRole("button", { name: "Copy into my story" }));
    await view.settle();
    expect(view.getByText("6 moments were added after your last moment.")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Copy into my story" }));
    await view.settle();

    const points = storedPoints(view.host);
    expect(points).toHaveLength(1 + 2 * EXAMPLE_MOMENTS.length);
    expect(new Set(points.map((point) => point.id)).size).toBe(points.length);
    expect(points[0]?.id).toBe("mine");
    const copied = points.slice(1);
    expect(copied.map((point) => point.content.title)).toEqual([...EXAMPLE_MOMENTS, ...EXAMPLE_MOMENTS].map((moment) => moment.title.en));
    const slots = new Map(story.slots.map((slot) => [slot.shapeSlot, slot.id]));
    expect(copied.map((point) => point.content.slotId)).toEqual([...EXAMPLE_MOMENTS, ...EXAMPLE_MOMENTS].map((moment) => slots.get(moment.part)));
    expect(copied.every((point) => point.content.summary !== "" && point.content.state === "idea")).toBe(true);
    const ranks = points.map((point) => point.content.rank);
    expect(ranks.every((rank, index) => index === 0 || compareRanks(ranks[index - 1] ?? "", rank) < 0)).toBe(true);
    expect(view.getByRole("button", { name: "Show my moments" })).toBeTruthy();
  });

  test("the button of a running copy stays in the keyboard path and says it is busy", async () => {
    const view = await open(EMPTY_STORY);

    fireEvent.click(view.getByRole("button", { name: "Copy into my story" }));
    const busy = view.getByRole("button", { name: "Copying…" });
    expect(busy.getAttribute("aria-disabled")).toBe("true");
    expect(busy.hasAttribute("disabled")).toBe(false);
    fireEvent.click(busy);
    await view.settle();
    expect(storedPoints(view.host)).toHaveLength(EXAMPLE_MOMENTS.length);
  });

  test("a copy whose answer got lost is tried again with the same ids and makes one set", async () => {
    const view = await open(EMPTY_STORY);
    view.trouble.answerLost = true;

    await view.user.click(view.getByRole("button", { name: "Copy into my story" }));
    await view.settle();
    expect(view.getByText(/unclear whether the example was copied/)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Try again" }));
    await view.settle();

    const points = storedPoints(view.host);
    expect(points).toHaveLength(EXAMPLE_MOMENTS.length);
    expect(points.every((point) => point.content.slotId === "")).toBe(true);
  });

  test("a copy whose answer got lost keeps its ids when the person leaves and comes back", async () => {
    const view = await open(EMPTY_STORY);
    view.trouble.answerLost = true;

    await view.user.click(view.getByRole("button", { name: "Copy into my story" }));
    await view.settle();
    await view.user.click(view.getByRole("tab", { name: "Threads" }));
    await view.user.click(view.getByRole("tab", { name: "Example" }));
    await view.user.click(view.getByRole("button", { name: /Copy into my story|Try again/ }));
    await view.settle();

    expect(storedPoints(view.host)).toHaveLength(EXAMPLE_MOMENTS.length);
  });

  test("a refused copy says so and makes nothing", async () => {
    const view = await open(EMPTY_STORY);
    view.trouble.refused = "Not now.";

    await view.user.click(view.getByRole("button", { name: "Copy into my story" }));
    await view.settle();

    expect(view.getByText(/The example was not copied/)).toBeTruthy();
    expect(storedPoints(view.host)).toEqual([]);
  });

  test("who may only read sees why there is nothing to copy with", async () => {
    const view = await open(backbone(), { role: "VIEWER" });

    expect(view.getByText(/cannot be copied into it/)).toBeTruthy();
    expect(view.queryByRole("button", { name: "Copy into my story" })).toBeNull();
  });

  test("speaks Japanese", async () => {
    const view = await open(EMPTY_STORY, { language: "ja" });

    expect(view.getByRole("button", { name: "自分のストーリーにコピー" })).toBeTruthy();
    expect(view.getByText("切れたケーブルから信号が届く")).toBeTruthy();
  });
});
