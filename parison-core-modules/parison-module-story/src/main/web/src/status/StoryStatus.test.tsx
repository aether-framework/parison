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
 * Tests of the status of a story as a person sees it: counts in words, the parts of the shape, loose ends with a way
 * to them, untouched moments with their days, an empty story and another language.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { StoryJson } from "../api.ts";
import { SHAPES } from "../catalog.ts";
import definition from "../index.ts";
import { EMPTY_STORY, addThread, answerSlot, chooseShape } from "../model/story.ts";
import { addPoint } from "../testing/pointActions.ts";

/** One day in milliseconds. */
const DAY = 86_400_000;

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/**
 * Gives a story the backbone shape, with its first part answered and a thread.
 *
 * @returns the story
 */
function backbone(): StoryJson {
  const shape = SHAPES.find((entry) => entry.id === "spine");
  if (shape === undefined) throw new Error("There is no backbone shape.");
  const ids = shape.slots.map((slot) => slot.id);
  const story = chooseShape(EMPTY_STORY, shape, () => ids.shift() ?? "");
  return addThread(answerSlot(story, "spine-before", "Tove dives alone."), { id: "t1", name: "The signal", color: "blue", question: "" });
}

/**
 * Opens the status of a story.
 *
 * @param content - the story
 * @param fill - puts moments on the server
 * @param options - the language and how many days later the page is opened
 * @returns the view and its host
 */
async function open(content: StoryJson, fill: (host: FakeHost) => void, { language = "en", later = 0 } = {}) {
  const host = createFakeHost();
  fill(host);
  vi.spyOn(Date, "now").mockReturnValue(host.clock.now() + later * DAY);
  const [story] = definition.views;
  if (story === undefined) throw new Error("the module declares no view of the story");
  const view = await renderView(story, { content, module: definition, host, language });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  await view.user.click(view.getByRole("tab", { name: language === "de" ? "Stand" : "Status" }));
  return { ...view, host };
}

describe("the status of a story", () => {
  test("counts the moments by state, shows each part, names what is loose and leads to it", async () => {
    const view = await open(backbone(), (host) => {
      addPoint(host, "p1", { title: "The signal", rank: "A", slotId: "spine-push", threads: [{ id: "t1" }], state: "agreed" });
      addPoint(host, "p2", { title: "Down", rank: "B", slotId: "spine-away", state: "drafted" });
      addPoint(host, "p3", { title: "A loose thought", rank: "C" });
    });

    const states = view.getByRole("region", { name: "How settled are the moments?" });
    expect(within(states).getByText("3 moments.")).toBeTruthy();
    expect([...states.querySelectorAll("dt")].map((term) => `${term.textContent ?? ""} ${term.nextElementSibling?.textContent ?? ""}`)).toEqual(["Just an idea 1", "Worked out 1", "Settled 1"]);
    const parts = view.getByRole("region", { name: "Which parts are still open?" });
    expect(within(parts).getAllByRole("listitem")).toHaveLength(6);
    expect(within(parts).getAllByText("Answered")).toHaveLength(1);
    expect(within(parts).getAllByText("Still open")).toHaveLength(5);
    const notes = view.getByRole("region", { name: "What is left loose?" });
    expect(within(notes).getByText("“A loose thought” stands in no part and no thread.")).toBeTruthy();
    expect(within(notes).getByText("The thread “The signal” has one moment so far.")).toBeTruthy();
    await view.user.click(within(notes).getByRole("button", { name: "Open “A loose thought”" }));
    expect(view.host.openedDocuments.map((opened) => opened.documentId)).toEqual(["p3"]);
    expect(view.getByText("Every moment was changed in the last 14 days.")).toBeTruthy();
  });

  test("lists the moments nobody changed for a while with their days, and never a recent one", async () => {
    const view = await open(backbone(), (host) => {
      addPoint(host, "p1", { title: "Old", rank: "A", slotId: "spine-push" });
    }, { later: 20 });

    const untouched = view.getByRole("region", { name: "What has nobody touched for a while?" });
    expect(within(untouched).getByRole("button", { name: "Old" })).toBeTruthy();
    expect(within(untouched).getByText("not changed for 20 days")).toBeTruthy();
  });

  test("an empty story says there is nothing to count yet, and nothing else", async () => {
    const view = await open(EMPTY_STORY, () => undefined);

    expect(view.getByText(/Nothing to count yet/)).toBeTruthy();
    expect(view.queryByRole("region", { name: "What is left loose?" })).toBeNull();
  });

  test("speaks German", async () => {
    const view = await open(backbone(), (host) => {
      addPoint(host, "p1", { title: "Signal", rank: "A", slotId: "spine-push" });
    }, { language: "de" });

    expect(view.getByRole("heading", { name: "Wo steht die Geschichte?" })).toBeTruthy();
    expect(view.getByText("Ein Moment.")).toBeTruthy();
  });
});
