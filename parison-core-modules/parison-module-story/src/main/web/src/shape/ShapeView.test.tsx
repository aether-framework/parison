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
 * Tests of the story's shape on the screen: choosing one, answering its parts, writing moments into them, and that no
 * answer goes away, whatever the person or a colleague does with the shape.
 *
 * @packageDocumentation
 */

import { DOCUMENT_TIMING, createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { StoryJson } from "../api.ts";
import { SHAPES } from "../catalog.ts";
import definition from "../index.ts";
import { TEXT_LIMIT } from "../model/limits.ts";
import { answerSlot, chooseShape, EMPTY_STORY } from "../model/story.ts";
import { addPoint, playPointActions, storedPoints } from "../testing/pointActions.ts";

const [storyView] = definition.views;

/** The spine with a first answer; a slot's id is the key of its part. */
const SPINE = answerSlot(shaped(EMPTY_STORY, "spine"), "spine-before", "Tove dives alone.");

/**
 * Gives a story a shape whose slots have the keys of their parts as ids.
 *
 * @param story - the story
 * @param id - the key of the shape
 * @returns the story
 */
function shaped(story: StoryJson, id: string): StoryJson {
  const shape = SHAPES.find((entry) => entry.id === id);
  if (shape === undefined) throw new Error(`There is no shape ${id}.`);
  const there = new Set(story.slots.map((slot) => slot.shapeSlot));
  const ids = shape.slots.filter((slot) => !there.has(slot.id)).map((slot) => slot.id);
  return chooseShape(story, shape, () => ids.shift() ?? "");
}

/**
 * Opens the shape of a story.
 *
 * @param content - what the story says already
 * @param options - the host, the role and the language
 * @returns the rendered view
 */
async function open(content: StoryJson = EMPTY_STORY, options: Partial<RenderViewOptions<unknown>> & { readonly host?: FakeHost } = {}) {
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  const host = options.host ?? createFakeHost();
  const view = await renderView(storyView, { content, module: definition, ...options, host });
  /** Lets everything that is due happen. */
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 5; round += 1) await act(() => host.clock.advance(0));
  };
  await settle();
  await view.user.click(view.getByRole("tab", { name: "Shape" }));
  return {
    ...view,
    host,
    settle,
    story: () => view.content() as StoryJson,
    saved: () => host.server.get(view.documentId)?.content as StoryJson,
    save: () => act(() => host.clock.advance(DOCUMENT_TIMING.quietMs)),
    part: (name: string) => within(view.getByRole("region", { name })),
  };
}

afterEach(cleanup);

describe("choosing a shape", () => {
  test("a story without a shape shows four, each with its parts, and chooses none by itself", async () => {
    const view = await open();

    expect(view.getByRole("heading", { level: 1, name: "Which shape suits your story?" })).toBeTruthy();
    expect(view.getAllByRole("heading", { level: 2 }).map((heading) => heading.textContent)).toEqual(["Backbone", "Three acts", "Four steps", "Seasons"]);
    expect(within(view.getByRole("list", { name: "Parts of “Backbone”" })).getAllByRole("listitem")).toHaveLength(6);
    expect(view.getByText("A good one to begin with")).toBeTruthy();
    expect(view.document.handle.dirty).toBe(false);
  });

  test("the ending marks the shape that fits it, and any other can be taken", async () => {
    const view = await open({ ...EMPTY_STORY, ending: "well" });

    expect(within(view.getByRole("listitem", { name: "Three acts" })).getByText("Fits the ending you chose")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Take the shape “Four steps”" }));
    expect(view.story().shape).toBe("four-part");
    expect(view.story().slots).toHaveLength(4);
    const title = view.getByRole("heading", { level: 1, name: "The shape of your story" });
    expect(document.activeElement).toBe(title);
    expect(view.getAllByRole("textbox")).toHaveLength(4);
  });

  test("another shape keeps every answer, says so, and shows the old ones to copy", async () => {
    const view = await open(SPINE);
    await view.user.click(view.getByRole("button", { name: "Take another shape" }));
    expect(view.getByText(/^Your answers stay/)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Take the shape “Three acts”" }));

    expect(view.getByText(/The shape is now “Three acts”\. Every answer from before is still here/)).toBeTruthy();
    const earlier = view.part("From an earlier shape");
    expect(earlier.getByText("Tove dives alone.")).toBeTruthy();
    await view.user.click(earlier.getByRole("button", { name: "Copy the answer of “Before it starts” into a part" }));
    await view.user.click(view.getByRole("menuitem", { name: "Middle: the lowest moment" }));
    expect(view.getByText(/^Copied into “Middle: the lowest moment”/)).toBeTruthy();
    expect((view.part("Middle: the lowest moment").getByRole("textbox") as HTMLTextAreaElement).value).toBe("Tove dives alone.");
    expect(view.story().slots.find((slot) => slot.id === "spine-before")?.answer).toBe("Tove dives alone.");
    await view.save();
    expect(view.saved().slots.filter((slot) => slot.answer === "Tove dives alone.")).toHaveLength(2);
  });

  test("Esc leaves the shape as it is and gives the keyboard back", async () => {
    const view = await open(SPINE);
    await view.user.click(view.getByRole("button", { name: "Take another shape" }));
    await view.user.keyboard("{Escape}");

    expect(view.story()).toEqual(SPINE);
    expect(document.activeElement).toBe(view.getByRole("button", { name: "Take another shape" }));
  });

  test("a shape of a newer version is named as such, and its answers stay", async () => {
    const view = await open({ ...SPINE, shape: "spiral" });

    expect(view.getByText(/shape from a newer version/)).toBeTruthy();
    expect(view.part("From an earlier shape").getByText("Tove dives alone.")).toBeTruthy();
    expect(view.document.handle.dirty).toBe(false);
  });

  test("a part that is there twice can lose its empty one only", async () => {
    const view = await open({ ...SPINE, slots: [...SPINE.slots, { id: "again", shapeSlot: "spine-before", answer: "", state: "open" }] });

    const remove = view.getAllByRole("button", { name: "Remove this empty one" });
    expect(remove).toHaveLength(1);
    await view.user.click(remove[0] as HTMLElement);
    expect(view.story().slots).toEqual(SPINE.slots);
  });
});

describe("the parts", () => {
  test("an answer is saved as typed; a question put off stays a question and can be answered at once", async () => {
    const view = await open(SPINE);
    const part = view.part("What it costs");

    await view.user.click(part.getByRole("button", { name: "Ask me later" }));
    expect(part.getByText("Put off for later.")).toBeTruthy();
    expect(view.story().slots.find((slot) => slot.id === "spine-price")?.state).toBe("ask-later");
    expect(document.activeElement).toBe(part.getByRole("button", { name: "Take it up again" }));
    await view.user.type(part.getByRole("textbox"), "Her tools");
    expect(part.queryByText("Put off for later.")).toBeNull();
    await view.save();
    expect(view.saved().slots.find((slot) => slot.id === "spine-price")?.answer).toBe("Her tools");
  });

  test("a colleague's other shape does not take the field away while the person types", async () => {
    const view = await open(SPINE);
    const field = view.part("What it costs").getByRole("textbox");
    await view.user.type(field, "Her to");
    view.host.server.edit(view.documentId, (content) => shaped(content as StoryJson, "seasons"));
    await act(() => view.host.clock.advance(60_000));
    expect(view.story().shape).toBe("seasons");
    expect(document.activeElement).toBe(field);
    await view.user.type(field, "ols");

    await view.save();
    expect(view.saved().slots.find((slot) => slot.id === "spine-price")?.answer).toBe("Her tools");
    expect(view.getByText(/The shape is now “Seasons”/)).toBeTruthy();
    await view.user.click(view.getByRole("heading", { level: 1 }));
    expect(view.part("From an earlier shape").getByText("Her tools")).toBeTruthy();
  });

  test("a colleague's answer to the same part stands beside the person's own", async () => {
    const view = await open(SPINE);
    const part = view.part("Before it starts");
    await view.user.type(part.getByRole("textbox"), " And sings.");
    view.host.server.edit(view.documentId, (content) => answerSlot(content as StoryJson, "spine-before", "Tove dives with Ada."));
    await act(() => view.host.clock.advance(60_000));

    expect((part.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Tove dives alone. And sings.");
    expect(part.getByText("Tove dives with Ada.")).toBeTruthy();
    await view.user.click(part.getByRole("button", { name: "Keep mine" }));
    await view.save();
    expect(view.saved().slots.find((slot) => slot.id === "spine-before")?.answer).toBe("Tove dives alone. And sings.");
  });

  test("an answer of an earlier shape that is too long to be saved can be shortened there", async () => {
    const view = await open(shaped({ ...SPINE, slots: SPINE.slots.map((slot) => (slot.id === "spine-before" ? { ...slot, answer: "x".repeat(TEXT_LIMIT + 1) } : slot)) }, "seasons"));

    const field = view.part("From an earlier shape").getByRole("textbox");
    await view.user.type(field, "{Backspace}");
    expect(view.story().slots.find((slot) => slot.id === "spine-before")?.answer).toHaveLength(TEXT_LIMIT);
  });

  test("a person who may only read sees every answer and nothing to press for writing", async () => {
    const view = await open(shaped(SPINE, "seasons"), { role: "VIEWER" });

    expect(view.getByText("Tove dives alone.")).toBeTruthy();
    expect(view.getAllByRole("textbox").every((field) => (field as HTMLTextAreaElement).readOnly)).toBe(true);
    expect(view.getAllByText(/only read/)).toHaveLength(1);
    expect(view.queryAllByRole("button")).toEqual([]);
  });

  test("a reader of a story without a shape is told that there is none", async () => {
    const view = await open(EMPTY_STORY, { role: "VIEWER" });

    expect(view.getByRole("heading", { level: 1, name: "Nobody has chosen a shape for this story yet." })).toBeTruthy();
    expect(view.queryAllByRole("button")).toEqual([]);
  });
});

describe("the moments of a part", () => {
  test("moments are written into a part with the keyboard alone and go where the part is", async () => {
    const host = createFakeHost();
    playPointActions(host);
    addPoint(host, "first", { title: "She dives", rank: "B", slotId: "spine-before" });
    addPoint(host, "last", { title: "Someone answers", rank: "T", slotId: "spine-after" });
    const view = await open(SPINE, { host });
    const part = view.part("What sets it off");

    part.getByRole("button", { name: "Add a story point here" }).focus();
    await view.user.keyboard("{Enter}");
    expect(document.activeElement).toBe(part.getByRole("textbox", { name: "What happens in “What sets it off”?" }));
    await view.user.keyboard("A dead cable hums{Enter}She follows it{Enter}");
    await view.settle();
    expect(storedPoints(host).map(({ content }) => [content.title, content.slotId])).toEqual([["She dives", "spine-before"], ["A dead cable hums", "spine-push"], ["She follows it", "spine-push"], ["Someone answers", "spine-after"]]);
    expect(part.getByRole("button", { name: "She follows it" })).toBeTruthy();
    await view.user.keyboard("{Escape}");
    expect(document.activeElement).toBe(part.getByRole("button", { name: "Add a story point here" }));
  });

  test("a sentence that was begun stays when the field is closed, and goes on in the list", async () => {
    const host = createFakeHost();
    playPointActions(host);
    const view = await open(SPINE, { host });
    await view.user.click(view.part("What sets it off").getByRole("button", { name: "Add a story point here" }));
    await view.user.keyboard("A dead ca{Escape}");

    await view.user.click(view.part("What it costs").getByRole("button", { name: "Go on writing your moment here" }));
    expect((view.part("What it costs").getByRole("textbox", { name: /^What happens in/ }) as HTMLTextAreaElement).value).toBe("A dead ca");
    await view.user.click(view.getByRole("tab", { name: "What happens" }));
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("A dead ca");
  });

  test("a moment the server refuses is said beside its part, with the way to take care of it", async () => {
    const host = createFakeHost();
    const trouble = playPointActions(host);
    trouble.refused = "The project is full.";
    const view = await open(SPINE, { host });
    const part = view.part("What sets it off");
    await view.user.click(part.getByRole("button", { name: "Add a story point here" }));
    await view.user.keyboard("A dead cable hums{Enter}");
    await view.settle();

    expect(part.getByText(/Not saved yet\. .*The project is full/)).toBeTruthy();
    await view.user.click(part.getByRole("button", { name: "See it in “What happens”" }));
    expect(view.getByText("A dead cable hums")).toBeTruthy();
  });

  test("moments that could not be read are never shown as none", async () => {
    const host = createFakeHost();
    addPoint(host, "there", { title: "She dives", rank: "B", slotId: "spine-before" });
    host.server.failNext("read", { problem: "server" });
    const view = await open({ ...SPINE, slots: [...SPINE.slots, { id: "again", shapeSlot: "spine-before", answer: "", state: "open" }] }, { host });

    expect(view.getByRole("alert").textContent).toContain("Not every moment could be read");
    expect(view.queryByRole("button", { name: "Remove this empty one" })).toBeNull();
  });
});
