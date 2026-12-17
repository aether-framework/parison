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
 * Tests of the characters in the first questions, and of the ways on after them: a picked name is added and nothing
 * typed is replaced, and no character and no arc is made along the way.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { StoryJson } from "../api.ts";
import definition from "../index.ts";
import { answerOf, EMPTY_STORY, setAnswer } from "../model/story.ts";
import { addCharacters, CHARACTERS } from "../testing/arcActions.ts";

const [storyView] = definition.views;

/**
 * Makes a host with two characters and the list they are in.
 *
 * @returns the host
 */
function project(): FakeHost {
  const host = createFakeHost();
  addCharacters(host, { juno: "Juno", keeper: "The Keeper" });
  host.server.add({ id: "list", module: "core.npc", type: "cast", name: "Characters", content: {} });
  return host;
}

/**
 * Opens the question about the lead.
 *
 * @param content - what the story says
 * @param options - the host, the modules and the role
 * @returns the rendered view
 */
async function open(content: StoryJson = EMPTY_STORY, options: Partial<RenderViewOptions<unknown>> & { readonly host?: FakeHost } = {}) {
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  const host = options.host ?? project();
  const opened = vi.spyOn(host, "openDocument");
  const before = host.server.list().length;
  const view = await renderView(storyView, { content: setAnswer(content, "setting", "A lighthouse"), module: definition, modules: [CHARACTERS], ...options, host });
  /** Lets everything that is due happen. */
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 5; round += 1) await act(() => host.clock.advance(0));
  };
  await settle();
  return {
    ...view, host, opened, settle,
    story: () => view.content() as StoryJson,
    field: () => view.getByRole("textbox", { name: /^Who|^Whose/ }) as HTMLTextAreaElement,
    made: () => host.server.list().length - before - 1,
    /**
     * Picks a character with the keyboard alone.
     *
     * @param name - the name
     */
    pick: async (name: string): Promise<void> => {
      const box = view.getByRole("combobox", { name: "Take a character of the project" });
      act(() => box.focus());
      await view.user.keyboard("{Enter}");
      await view.user.keyboard(name);
      await view.user.keyboard("{ArrowDown}{Enter}");
    },
  };
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("a character of the project in an answer", () => {
  test("picking puts the name in, makes nothing, and one undo takes it out again", async () => {
    const view = await open();
    await view.pick("Juno");

    expect(view.field().value).toBe("Juno");
    expect(view.getByText("Juno is in your answer now.")).toBeTruthy();
    expect(view.made()).toBe(0);
    act(() => view.document.handle.history.undo());
    expect(view.field().value).toBe("");
  });

  test("what was typed stays, and the same name is not added twice", async () => {
    const view = await open();
    await view.user.type(view.field(), "Somebody who repairs lamps");
    await view.pick("Juno");
    expect(view.field().value).toBe("Somebody who repairs lamps\nJuno");
    await view.pick("Juno");

    expect(view.field().value).toBe("Somebody who repairs lamps\nJuno");
    expect(view.getByText("Juno is in your answer already.")).toBeTruthy();
  });

  test("while a colleague's answer waits for a choice, the name goes into the person's own version", async () => {
    const view = await open();
    await view.user.type(view.field(), "Mine");
    view.host.server.edit(view.documentId, (content) => setAnswer(content as StoryJson, "lead", "Theirs"), { username: "ada", displayName: "Ada" });
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));
    await view.pick("Juno");

    expect(view.field().value).toBe("Mine\nJuno");
    expect(view.getByText("Theirs")).toBeTruthy();
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs));
    expect(answerOf(view.host.server.get(view.documentId)?.content as StoryJson, "lead")).toBe("Theirs");
  });

  test("a new character is made where characters are made", async () => {
    const view = await open();
    await view.user.click(view.getByRole("button", { name: "Make a new character" }));

    expect(view.opened).toHaveBeenLastCalledWith("list", null);
    expect(view.made()).toBe(0);
  });

  test("a project without characters says so once and shows the way, and the question can be answered all the same", async () => {
    const host = createFakeHost();
    host.server.add({ id: "list", module: "core.npc", type: "cast", name: "Characters", content: {} });
    const view = await open(EMPTY_STORY, { host });

    expect(view.getAllByText(/This project has no characters yet/)).toHaveLength(1);
    expect(view.getByRole("button", { name: "Go to Characters" })).toBeTruthy();
    expect(view.queryByRole("combobox")).toBeNull();
    await view.user.type(view.field(), "Somebody");
    expect(answerOf(view.story(), "lead")).toBe("Somebody");
    expect(view.made()).toBe(0);
  });

  test("with the characters switched off the question stands on its own", async () => {
    const view = await open(EMPTY_STORY, { modules: [] });

    expect(view.field()).toBeTruthy();
    expect(view.queryByRole("combobox")).toBeNull();
  });

  test("when the role is lowered meanwhile, the text stays and nothing is offered anymore", async () => {
    const view = await open();
    await view.user.type(view.field(), "Somebody");
    await act(async () => {
      view.host.setRole("VIEWER");
      await view.host.clock.advance(0);
    });

    expect(view.field().value).toBe("Somebody");
    expect(view.queryByRole("combobox")).toBeNull();
  });
});

describe("after the first questions", () => {
  /** A story with an answer to every question. */
  const ANSWERED = ["lead", "opposition", "logline", "change"].reduce((story, question) => setAnswer(story, question, `My ${question}`), setAnswer(EMPTY_STORY, "ending", "well"));

  test("the answers lead to the shape and to the characters", async () => {
    const view = await open(ANSWERED);
    await view.user.click(view.getByRole("button", { name: "Write about the characters" }));
    await view.settle();
    expect(view.getByRole("tab", { name: "Characters" }).getAttribute("aria-selected")).toBe("true");

    await view.user.click(view.getByRole("tab", { name: "The idea" }));
    await view.user.click(view.getByRole("button", { name: "Find a shape for it" }));
    await view.settle();
    expect(view.getByRole("tab", { name: "Shape" }).getAttribute("aria-selected")).toBe("true");
    expect(view.story().shape).toBe(EMPTY_STORY.shape);
  });

  test("somebody who only reads is offered no way that changes something", async () => {
    const view = await open(ANSWERED, { role: "VIEWER" });

    expect(view.queryByRole("button", { name: "Find a shape for it" })).toBeNull();
  });
});
