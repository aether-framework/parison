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
 * Tests of the cast on the screen: who is in the story, beginning an arc, and that what could not be read is never
 * shown as nothing.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { StoryJson } from "../api.ts";
import definition from "../index.ts";
import { EMPTY_STORY, setAnswer } from "../model/story.ts";
import { addArc, addCharacters, CHARACTERS, playArcActions, storedArcs } from "../testing/arcActions.ts";
import { addPoint, requestError } from "../testing/pointActions.ts";

const [storyView] = definition.views;

/** A story that names two characters. */
const STORY = setAnswer(setAnswer(EMPTY_STORY, "lead", "Juno, who repairs lamps"), "opposition", "The Keeper");

/**
 * Makes a host with three characters.
 *
 * @returns the host
 */
function project(): FakeHost {
  const host = createFakeHost();
  addCharacters(host, { juno: "Juno", keeper: "The Keeper", mole: "Mole" });
  return host;
}

/**
 * Opens the cast of a story.
 *
 * @param content - what the story says
 * @param options - the host, the modules, the role and the language
 * @returns the rendered view
 */
async function open(content: StoryJson = STORY, options: Partial<RenderViewOptions<unknown>> & { readonly host?: FakeHost } = {}) {
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  const host = options.host ?? project();
  const opened = vi.spyOn(host, "openDocument");
  const view = await renderView(storyView, { content, module: definition, modules: [CHARACTERS], ...options, host });
  /** Lets everything that is due happen. */
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 5; round += 1) await act(() => host.clock.advance(0));
  };
  await settle();
  await view.user.click(view.getAllByRole("tab")[2] as HTMLElement);
  await settle();
  return { ...view, host, opened, settle, rows: () => [...view.getByRole("list", { name: "People in the story" }).children].map((row) => row as HTMLElement) };
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("who is in the story", () => {
  test("whoever the first answers name is there without anybody choosing, and nothing is made behind their back", async () => {
    const view = await open();

    expect(view.rows().map((row) => row.querySelector("p")?.textContent)).toEqual(["Juno", "The Keeper"]);
    expect(within(view.rows()[0] as HTMLElement).getByText("The story is about them")).toBeTruthy();
    expect(within(view.rows()[1] as HTMLElement).getByText("Stands in the way")).toBeTruthy();
    expect(view.getAllByText("In no moment yet")).toHaveLength(2);
    expect(storedArcs(view.host)).toEqual([]);
  });

  test("a row tells what is written and in how many moments somebody is, and opens it", async () => {
    const host = project();
    addArc(host, "a1", "mole", { role: "ally", want: "Light", voice: "Whispers" });
    addPoint(host, "p1", { title: "A knock", rank: "V", people: [{ id: "x", character: { character: { document: "mole" } } }] });
    const view = await open(EMPTY_STORY, { host });

    const [row] = view.rows();
    expect(row?.textContent).toContain("2 of 6 questions answered");
    expect(row?.textContent).toContain("In one moment");
    expect(row?.textContent).toContain("Helps");
    await view.user.click(view.getByRole("button", { name: "Open what is written about Mole" }));
    expect(view.opened).toHaveBeenLastCalledWith("a1", null);
  });

  test("without characters it says so, makes none and shows where they are made", async () => {
    const host = createFakeHost();
    host.server.add({ id: "list", module: "core.npc", type: "cast", name: "Characters", content: {} });
    const view = await open(EMPTY_STORY, { host });

    expect(view.getByRole("heading", { level: 1, name: "Nobody is in your story yet" })).toBeTruthy();
    expect(view.getByText(/This project has no characters yet/)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Go to Characters" }));
    expect(view.opened).toHaveBeenLastCalledWith("list", null);
    expect(host.server.list().filter((document) => document.type === "character")).toEqual([]);
  });

  test("without the list of characters it says in words how to get one", async () => {
    const view = await open(EMPTY_STORY, { host: createFakeHost() });

    expect(view.getByText(/makes the document “Characters” first/)).toBeTruthy();
    expect(view.queryByRole("button", { name: "Go to Characters" })).toBeNull();
  });

  test("with the characters switched off, what is written stays and can be opened", async () => {
    const host = project();
    addArc(host, "a1", "juno", { want: "Home" });
    const view = await open(STORY, { host, modules: [] });

    expect(view.getByText(/Characters are switched off in this project/)).toBeTruthy();
    expect(view.getByRole("button", { name: /^Open what is written about/ })).toBeTruthy();
    expect(view.queryByRole("combobox")).toBeNull();
  });

  test("somebody who only reads sees everything and is offered nothing to change", async () => {
    const host = project();
    addArc(host, "a1", "juno", { want: "Home" });
    const view = await open(STORY, { host, role: "VIEWER" });

    expect(view.getByText("You can only read this story right now.")).toBeTruthy();
    expect(view.getByRole("button", { name: "Open what is written about Juno" })).toBeTruthy();
    expect(view.queryByRole("button", { name: /^Write about/ })).toBeNull();
    expect(view.queryByRole("combobox")).toBeNull();
  });
});

describe("what could not be read", () => {
  test("an arc nobody could read is never shown as nothing written", async () => {
    const host = project();
    addArc(host, "a1", "juno", { want: "Home" });
    host.server.failNext("read", { problem: "server" });
    const view = await open(STORY, { host });

    expect(view.getByText(/Not everything written about the characters could be read/)).toBeTruthy();
    expect(view.queryByText("Nothing written yet")).toBeNull();
    expect(view.getAllByText("Could not check whether something is written")).toHaveLength(2);
    await view.user.click(view.getByRole("button", { name: "Read again" }));
    await view.settle();
    expect(view.getByText("1 of 6 questions answered")).toBeTruthy();
    expect(view.queryByText(/could be read, so some/)).toBeNull();
  });

  test("a moment nobody could read is never shown as no moment", async () => {
    const host = project();
    addPoint(host, "p1", { title: "A knock", rank: "V", people: [{ id: "x", character: { character: { document: "juno" } } }] });
    host.server.failNext("read", { problem: "server" });
    const view = await open(STORY, { host });

    expect(view.getByText(/Not every moment could be read/)).toBeTruthy();
    expect(view.queryByText("In no moment yet")).toBeNull();
  });
});

describe("beginning an arc", () => {
  test("a press makes one arc with the role of the first answers, and opens it", async () => {
    const view = await open();
    playArcActions(view.host);
    await view.user.click(view.getByRole("button", { name: "Write about The Keeper" }));
    await view.settle();

    const [arc, ...more] = storedArcs(view.host);
    expect(more).toEqual([]);
    expect(arc?.content).toMatchObject({ role: "opposition", want: "", character: { character: { document: "keeper" } } });
    expect(view.opened).toHaveBeenLastCalledWith(arc?.id, null);
  });

  test("the button of a running begin stays in the keyboard path, says it is busy and begins once", async () => {
    const view = await open();
    playArcActions(view.host);
    const button = view.getByRole("button", { name: "Write about The Keeper" });
    fireEvent.click(button);
    fireEvent.click(button);
    expect(button.getAttribute("aria-disabled")).toBe("true");
    expect(button.hasAttribute("disabled")).toBe(false);
    await view.settle();
    expect(storedArcs(view.host)).toHaveLength(1);
  });

  test("somebody else of the project is found by name with the keyboard alone", async () => {
    const view = await open();
    playArcActions(view.host);
    const box = view.getByRole("combobox", { name: "Take a character into the story" });
    act(() => box.focus());
    await view.user.keyboard("{Enter}");
    await view.user.keyboard("Mole");
    await view.user.keyboard("{ArrowDown}{Enter}");
    await view.settle();

    expect(storedArcs(view.host).map((arc) => arc.content.character?.character.document)).toEqual(["mole"]);
    expect(storedArcs(view.host)[0]?.content.role).toBe("other");
  });

  test("a lost answer is said, and trying again makes no second arc", async () => {
    const view = await open();
    const trouble = playArcActions(view.host);
    trouble.answerLost = true;
    await view.user.click(view.getByRole("button", { name: "Write about Juno" }));
    await view.settle();

    expect(view.opened).not.toHaveBeenCalled();
    expect(storedArcs(view.host)).toHaveLength(1);
    const again = view.queryByRole("button", { name: "Write about Juno" }) ?? view.getByRole("button", { name: "Open what is written about Juno" });
    await view.user.click(again);
    await view.settle();
    expect(storedArcs(view.host)).toHaveLength(1);
    expect(view.opened).toHaveBeenLastCalledWith(storedArcs(view.host)[0]?.id, null);
  });

  test("the second of two people comes to the arc of the first", async () => {
    const view = await open();
    const trouble = playArcActions(view.host);
    trouble.before = () => addArc(view.host, "theirs", "juno", { want: "Home" });
    await view.user.click(view.getByRole("button", { name: "Write about Juno" }));
    await view.settle();

    expect(storedArcs(view.host).map((arc) => [arc.id, arc.content.want])).toEqual([["theirs", "Home"]]);
    expect(view.opened).toHaveBeenLastCalledWith("theirs", null);
  });

  test("an arc in the trash is named as the reason, and a refusal is said with its own", async () => {
    const view = await open();
    const trouble = playArcActions(view.host);
    trouble.trashed.add("juno");
    await view.user.click(view.getByRole("button", { name: "Write about Juno" }));
    await view.settle();
    expect(view.getByText(/Juno already has such a page, but you cannot see it/)).toBeTruthy();

    trouble.refused = requestError("You may not write here.", 403);
    await view.user.click(view.getByRole("button", { name: "Write about The Keeper" }));
    await view.settle();
    expect(view.getByText(/The page for The Keeper was not made\./)).toBeTruthy();
    expect(storedArcs(view.host)).toEqual([]);
  });

  test("a refusal because somebody else was first opens their arc instead of saying the page is unseen", async () => {
    const view = await open();
    const trouble = playArcActions(view.host);
    trouble.before = () => addArc(view.host, "theirs", "juno", { want: "Home" });
    trouble.refused = requestError("The key is held by a document.", 409);
    await view.user.click(view.getByRole("button", { name: "Write about Juno" }));
    await view.settle();

    expect(view.opened).toHaveBeenLastCalledWith("theirs", null);
    expect(view.queryByText(/you cannot see it/)).toBeNull();
  });

  test("whoever went on to another place meanwhile is not pulled away from it", async () => {
    const view = await open();
    const trouble = playArcActions(view.host);
    let answer = (): void => undefined;
    trouble.late = new Promise((resolve) => { answer = resolve; });
    await view.user.click(view.getByRole("button", { name: "Write about Juno" }));
    expect(view.getByText("The page for Juno is being made …")).toBeTruthy();
    await view.user.click(view.getByRole("tab", { name: "Threads" }));
    answer();
    await view.settle();

    expect(storedArcs(view.host)).toHaveLength(1);
    expect(view.opened).not.toHaveBeenCalled();
  });
});
