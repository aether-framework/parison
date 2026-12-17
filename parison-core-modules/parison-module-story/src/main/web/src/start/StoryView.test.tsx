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
 * Tests of the screen an empty story opens on: one question at a time, saved as the person types, skipped without a
 * trace, and nothing lost when a colleague answers the same question.
 *
 * @packageDocumentation
 */

import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { StoryJson } from "../api.ts";
import definition from "../index.ts";
import { LIST_LIMIT, TEXT_LIMIT, TEXT_NEARLY_FULL } from "../model/limits.ts";
import { EMPTY_STORY, setAnswer } from "../model/story.ts";

const [storyView] = definition.views;

/**
 * Opens the story.
 *
 * @param content - what it says already
 * @param options - the host, the role and the language
 * @returns the rendered view
 */
async function open(content: StoryJson = EMPTY_STORY, options: Partial<RenderViewOptions<unknown>> = {}) {
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  const view = await renderView(storyView, { content, module: definition, ...options });
  return { ...view, story: () => view.content() as StoryJson };
}

/** A story with an answer to every question. */
const ANSWERED = ["setting", "lead", "opposition", "logline", "change"].reduce((story, question) => setAnswer(story, question, `My ${question}`), setAnswer(EMPTY_STORY, "ending", "well"));

describe("the first questions", () => {
  afterEach(cleanup);

  test("an empty story asks one question, with a hint and an example, and nothing else to fill in", async () => {
    const view = await open();

    expect(view.getByRole("heading", { level: 1 }).textContent).toBe("Where does your game take place, and what do players notice there first?");
    const field = view.getByRole("textbox", { name: /^Where does your game take place/ });
    expect(view.getAllByRole("textbox")).toEqual([field]);
    const described = (field.getAttribute("aria-describedby") ?? "").split(" ").map((id) => view.container.querySelector(`#${CSS.escape(id)}`)?.textContent).join(" ");
    expect(described).toContain("A single room counts as much as a whole planet.");
    expect(described).toContain("a lighthouse whose rooms swap places every night");
    expect(view.getByText("1 of 6")).toBeTruthy();
    expect(view.getByText(/You do not need a story yet/)).toBeTruthy();
    expect(document.activeElement).not.toBe(field);
  });

  test("an answer is stored as it is typed, and the way on changes its name", async () => {
    const view = await open();

    expect(view.queryByRole("button", { name: "Next question" })).toBeNull();
    await view.user.type(view.getByRole("textbox"), "A lighthouse");
    expect(view.story().setting).toBe("A lighthouse");
    expect(view.getByText(/You do not need a story yet/), "nothing above the field goes away while the person types").toBeTruthy();
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));
    expect((view.host.server.get(view.documentId)?.content as StoryJson).setting).toBe("A lighthouse");
    expect(view.document.handle.history.canUndo).toBe(true);
    expect(view.getByRole("button", { name: "Next question" })).toBeTruthy();
  });

  test("skipping a question writes nothing and puts the keyboard into the next answer", async () => {
    const view = await open();

    await view.user.click(view.getByRole("button", { name: "Ask me later" }));

    const next = view.getByRole("textbox", { name: /^Who is your game about/ });
    expect(document.activeElement).toBe(next);
    expect(view.story()).toEqual(EMPTY_STORY);
    expect(view.document.handle.dirty).toBe(false);
    await view.user.type(next, "Juno");
    expect(view.story().answers).toEqual({ lead: "Juno" });
    await view.user.click(view.getByRole("button", { name: "Back" }));
    expect(view.getByRole("heading", { level: 1 }).textContent).toMatch(/^Where does your game take place/);
  });

  test("a story that was begun opens on its first open question and does not jump while it is answered", async () => {
    const view = await open(setAnswer(EMPTY_STORY, "setting", "A lighthouse"));

    const field = view.getByRole("textbox", { name: /^Who is your game about/ });
    expect(view.queryByText(/You do not need a story yet/)).toBeNull();
    await view.user.type(field, "Juno");
    expect(view.getByRole("textbox")).toBe(field);
    expect(view.getByRole("button", { name: /^Question 1: .*\(answered\)$/ })).toBeTruthy();
    expect(view.getByRole("button", { name: /^Question 2: .*\(answered\)$/ }).getAttribute("aria-current")).toBe("step");
    expect(view.getByRole("button", { name: /^Question 3: .*\(still open\)$/ })).toBeTruthy();
  });

  test("the ending is a choice, and not knowing it leaves the question open", async () => {
    const view = await open();
    await view.user.click(view.getByRole("button", { name: /^Question 6/ }));

    const unknown = view.getByRole("radio", { name: "I do not know yet" });
    expect(document.activeElement).toBe(unknown);
    expect((unknown as HTMLInputElement).checked).toBe(true);
    expect(view.getByRole("button", { name: "Ask me later" })).toBeTruthy();
    await view.user.click(view.getByRole("radio", { name: /^Open/ }));
    expect(view.story().ending).toBe("open");
    expect(view.story().shape).toBe("");
    await view.user.click(view.getByRole("button", { name: "See my answers" }));
    expect(document.activeElement).toBe(view.getByRole("heading", { level: 1, name: "What you know about your story" }));
    expect(view.getByText("Open: the game goes on for as long as you like")).toBeTruthy();
    expect(view.getByText(/^5 questions are still open/)).toBeTruthy();
  });

  test("a finished story opens on its answers, and each can be changed", async () => {
    const view = await open(ANSWERED);

    expect(view.getByText(/You have answered every first question/)).toBeTruthy();
    expect(view.getAllByRole("heading", { level: 2 })).toHaveLength(6);
    await view.user.click(view.getByRole("button", { name: /^Change the answer to: Who is your game about/ }));
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("My lead");
  });

  test("a person who may only read sees the answers and nothing to press for writing", async () => {
    const view = await open(setAnswer(EMPTY_STORY, "lead", "Juno"), { role: "VIEWER" });

    expect(view.getByText(/You can only read this story right now/)).toBeTruthy();
    expect(view.getAllByText(/only read/)).toHaveLength(1);
    expect(view.getByText("Juno")).toBeTruthy();
    expect(view.queryAllByRole("button")).toEqual([]);
  });

  test("an answer longer than the server stores says so and is not cut", async () => {
    const view = await open(setAnswer(EMPTY_STORY, "setting", "a".repeat(TEXT_LIMIT)));
    await view.user.click(view.getByRole("button", { name: /^Question 1/ }));

    await view.user.type(view.getByRole("textbox"), "b");

    expect(view.story().setting).toHaveLength(TEXT_LIMIT + 1);
const told = view.getByText("This text is too long. As long as it is, nothing you change here is saved.");
    expect(told.closest("[aria-live=polite]")).toBeTruthy();
    expect(view.getByText("Shorten it by one character. At most 100,000 fit.").closest("[aria-live]"), "the number is not read aloud with every letter").toBeNull();
    expect(view.queryByRole("button", { name: "Go to this text" }), "the text is here already").toBeNull();
    expect(view.getByRole("textbox").getAttribute("aria-invalid")).toBe("true");
  });

  test("every other screen says that nothing is saved while one text is too long, and leads to it", async () => {
    const view = await open(setAnswer(setAnswer(EMPTY_STORY, "setting", "a".repeat(TEXT_LIMIT + 1)), "lead", "Juno"));
    const stopped = () => view.queryByText("Nothing in this story is saved at the moment.");

    await view.user.click(view.getByRole("button", { name: /^Question 2/ }));
    expect(stopped()?.closest("[role=status]")?.textContent).toContain("Where does your game take place, and what do players notice there first?");
    await view.user.click(view.getByRole("button", { name: /^Question 6/ }));
    await view.user.click(view.getByRole("button", { name: /See my answers|Ask me later/ }));
    expect(view.getByRole("heading", { level: 1 }).textContent).toBe("What you know about your story");
    expect(stopped()).toBeTruthy();

    await view.user.click(view.getByRole("button", { name: "Go to this text" }));
    const field = view.getByRole("textbox", { name: /^Where does your game take place/ });
    expect(document.activeElement).toBe(field);
    expect(stopped()).toBeNull();
    await view.user.type(field, "{Backspace}");
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));
    expect((view.host.server.get(view.documentId)?.content as StoryJson).setting).toHaveLength(TEXT_LIMIT);
    expect(view.queryByText(/nothing you change here is saved/)).toBeNull();
  });

  test("a text that no question shows stops the saving just as plainly", async () => {
    const view = await open({ ...EMPTY_STORY, threads: [{ id: "t", name: "The key", color: "", question: "a".repeat(TEXT_LIMIT + 1) }] });

    expect(view.getByText("Nothing in this story is saved at the moment.").closest("[role=status]")?.textContent).toContain("The key");
    expect(view.queryByRole("button", { name: "Go to this text" })).toBeNull();
  });

  test("a list with too many entries stops the saving just as plainly", async () => {
    const threads = Array.from({ length: LIST_LIMIT + 1 }, (_, at) => ({ id: String(at), name: "", color: "", question: "" }));
    const view = await open({ ...EMPTY_STORY, threads });

    expect(view.getByText("Nothing in this story is saved at the moment.").closest("[role=status]")?.textContent).toContain("At most 10,000 fit.");
  });

  test("an answer says that it is nearly full before it is", async () => {
    const view = await open(setAnswer(EMPTY_STORY, "setting", "a".repeat(TEXT_NEARLY_FULL - 1)));
    await view.user.click(view.getByRole("button", { name: /^Question 1/ }));

    expect(view.queryByText(/nearly full/)).toBeNull();
    await view.user.type(view.getByRole("textbox"), "b");

    expect(view.getByText("This text is nearly full. At most 100,000 characters fit.")).toBeTruthy();
    expect(view.getByText("5,000 characters are left.")).toBeTruthy();
    expect(view.getByRole("textbox").getAttribute("aria-invalid")).toBeNull();
  });

  test("reads in German and Japanese", async () => {
    const german = await open(EMPTY_STORY, { language: "de" });
    expect(german.getByRole("textbox", { name: "Wo spielt dein Spiel, und was fällt einem dort als Erstes auf?" })).toBeTruthy();
    expect(german.getByRole("button", { name: "Später fragen" })).toBeTruthy();
    cleanup();
    const japanese = await open(EMPTY_STORY, { language: "ja" });
    expect(japanese.getByRole("button", { name: "あとで答える" })).toBeTruthy();
  });
});

describe("two people answer the same question", () => {
  afterEach(cleanup);

  /**
   * Types an answer, lets Ada save another one first, and waits for the notice.
   *
   * @returns the view, with the choice open
   */
  async function meet() {
    const view = await open();
    await view.user.type(view.getByRole("textbox"), "Mine");
    view.host.server.edit(view.documentId, (content) => setAnswer(content as StoryJson, "setting", "A ship"), { username: "ada", displayName: "Ada" });
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));
    return view;
  }

  test("the person keeps typing their own text, reads the other one and who wrote it, and nothing is written over", async () => {
    const view = await meet();

    const field = view.getByRole("textbox") as HTMLTextAreaElement;
    expect(field.value).toBe("Mine");
    expect(view.getByText("Ada changed this while you were working on it. It is saved as:")).toBeTruthy();
    expect(view.getByText("A ship")).toBeTruthy();
    expect(view.getByRole("button", { name: /^Question 1: .*needs your choice/ })).toBeTruthy();
    await view.user.type(field, " too");
    expect(field.value).toBe("Mine too");
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs));
    expect((view.host.server.get(view.documentId)?.content as StoryJson).setting).toBe("A ship");
  });

  test("keeping mine stores it, and the other text is still in the history", async () => {
    const view = await meet();

    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    expect(document.activeElement).toBe(view.getByRole("textbox"));
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));

    expect((view.host.server.get(view.documentId)?.content as StoryJson).setting).toBe("Mine");
    expect(JSON.stringify(view.host.server.history(view.documentId))).toContain("A ship");
    expect(view.queryByRole("button", { name: "Keep mine" })).toBeNull();
  });

  test("taking the other version shows it in the field", async () => {
    const view = await meet();

    await view.user.click(view.getByRole("button", { name: "Take the other version" }));

    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("A ship");
    expect(view.document.handle.conflicts).toEqual([]);
  });

  test("two different endings are a choice as well", async () => {
    const view = await open();
    await view.user.click(view.getByRole("button", { name: /^Question 6/ }));
    await view.user.click(view.getByRole("radio", { name: /^Well/ }));
    view.host.server.edit(view.documentId, (content) => setAnswer(content as StoryJson, "ending", "badly"), { username: "ada", displayName: "Ada" });
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));

    expect((view.getByRole("radio", { name: /^Well/ }) as HTMLInputElement).checked).toBe(true);
    expect(view.getByText("Badly: the goal is lost or costs too much", { selector: "blockquote" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    expect(view.story().ending).toBe("well");
  });
});
