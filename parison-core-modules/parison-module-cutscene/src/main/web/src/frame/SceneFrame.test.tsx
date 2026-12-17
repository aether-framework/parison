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
 * Tests a scene as a person writes it: lines one after another, by the keys, and while a colleague works in it.
 *
 * @packageDocumentation
 */

import type { ModuleUiDefinition } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, expect, test, vi } from "vitest";

import definition from "../index.ts";
import type { SceneContent } from "../scene/document.ts";
import { keyOf } from "./SceneFrame.tsx";
import { loadTranslation, SCENE_ID, Words } from "./wordsServer.ts";

/** A line as it is stored. */
const LINE = { $payload: "core.cutscene:line", version: 1, data: {} };

/** A pause as it is stored. */
const WAIT = { $payload: "core.cutscene:wait", version: 1, data: { millis: 1_000 } };

/** A step of a module nobody knows. */
const STRANGE = { id: "odd", extra: [1, { b: null }], step: { $payload: "acme.sky:fireworks", version: 7, z: 1, data: { rockets: 12 } } };

/** Two pauses around a choice that holds one, and a step nobody knows. */
const SCENE = {
  key: "k",
  cast: [{ id: "c1", who: { extra: "Mira" } }],
  steps: [
    { id: "a", step: WAIT },
    { id: "q", step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } },
    { id: "b", in: { step: "q", outcome: "yes" }, step: WAIT },
    { id: "z", step: WAIT },
    STRANGE,
  ],
} as unknown as SceneContent;

/** The server of the test: the words the table holds. */
let words = new Words();

/** The module that translates, as it is shipped. */
let translation: ModuleUiDefinition;

/** The pages of the test, whose clocks run when the test waits. */
const pages: FakeHost[] = [];

/**
 * Lets time pass on every page.
 *
 * @param millis - how long
 */
async function pass(millis: number): Promise<void> {
  for (const page of pages) await page.clock.advance(millis);
}

/**
 * Waits until something holds, while time passes on every page, so that what waits for the clock, such as sending typed
 * words, happens.
 *
 * @param read - reads what is checked
 * @param options - how long to wait
 * @returns the assertion
 */
function poll<T>(read: () => T, options?: { readonly timeout?: number }) {
  return expect.poll(async () => {
    await pass(100);
    return read();
  }, options);
}

/**
 * Opens a scene.
 *
 * @param content - the scene
 * @param confirm - what the person answers when they are asked
 * @returns the view and shorthands for what stands in it
 */
async function open(content: SceneContent, confirm: boolean | (() => boolean) = true) {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition, translation], confirm });
  host.setAction("core.cutscene.write_texts", async (input) => words.write(input));
  host.server.add({ id: SCENE_ID, module: "core.cutscene", type: "scene", content });
  words.attach(host);
  pages.push(host);
  const view = await renderView(entry, { content, module: definition, host, reopen: SCENE_ID });
  await pass(0);
  const scene = (): SceneContent => view.content() as SceneContent;
  return {
    view,
    scene,
    ids: () => scene().steps.map((step) => step.id),
    row: (id: string) => {
      const found = view.container.querySelector<HTMLElement>(`[data-row="${id}"]`);
      if (found === null) throw new Error(`no row ${id}`);
      return found;
    },
    field: () => {
      const found = view.container.querySelector<HTMLTextAreaElement>("[data-end] textarea");
      if (found === null) throw new Error("no field");
      return found;
    },
    sent: () => host.actionRuns("core.cutscene.write_texts").flatMap((run) => (run as { readonly texts: readonly { readonly text: string }[] }).texts.map((each) => each.text)),
  };
}

beforeAll(async () => {
  translation = await loadTranslation();
});
beforeEach(() => {
  localStorage.clear();
  words = new Words();
});
afterEach(() => {
  cleanup();
  pages.splice(0);
});

test("the key of a scene comes from its name", () => {
  expect(keyOf("The Baker's Festival!")).toBe("the_baker_s_festival");
  expect(keyOf("夜の祭り 2")).toBe("夜の祭り_2");
  expect(keyOf("…")).toBe("");
});

test("an empty scene asks what happens first, and a person writes line after line", async () => {
  const { view, scene, field, sent } = await open({ key: "", cast: [], steps: [] });
  expect(view.getByRole("heading", { name: "What happens in this scene?" })).toBeTruthy();
  expect(document.activeElement).toBe(field());
  await view.user.keyboard("Who wrote this?{Enter}");
  expect(view.getByRole("group", { name: "Who says this?" })).toBeTruthy();
  expect(scene().steps).toEqual([]);
  // Narration is the only answer an empty scene offers; who says the next line is not asked again.
  await view.user.keyboard("{Enter}And why?{Enter}");
  expect(document.activeElement).toBe(field());
  expect(field().value).toBe("");
  expect(scene().steps.map((step) => step.step)).toEqual([LINE, LINE]);
  expect(scene().key).not.toBe("");
  expect(view.getAllByRole("treeitem").map((row) => row.textContent)).toEqual([expect.stringContaining("Who wrote this?"), expect.stringContaining("And why?")]);
  await poll(sent).toEqual(["Who wrote this?", "And why?"]);
});

test("a name in front of a line lets that person speak, and they speak the next one too", async () => {
  const { view, scene, field } = await open({ key: "k", cast: [{ id: "c1", who: { extra: "Mira" } }], steps: [] });
  await view.user.type(field(), "Mira: Hello{Enter}Nobody there?{Enter}");
  expect(scene().steps.map((step) => step.step?.data)).toEqual([{ speaker: "c1" }, { speaker: "c1" }]);
});

test("somebody new is taken into the scene with their first line, and one undo takes both back", async () => {
  const { view, scene, field } = await open({ key: "k", cast: [], steps: [] });
  await view.user.click(view.getByRole("button", { name: "Who speaks: Nobody yet" }));
  await view.user.click(await view.findByRole("menuitem", { name: "Somebody new" }));
  await view.user.keyboard("Tom{Enter}");
  await view.user.type(field(), "Hi{Enter}");
  expect(scene().cast.map((member) => member.who)).toEqual([{ extra: "Tom" }]);
  expect(scene().steps[0]?.step?.data).toEqual({ speaker: scene().cast[0]?.id });
  await view.user.keyboard("{Control>}z{/Control}");
  expect([scene().cast, scene().steps]).toEqual([[], []]);
});

test("the steps are walked, moved, doubled and deleted by the keys alone", async () => {
  const { view, ids, row, field, scene } = await open(SCENE);
  act(() => row("a").focus());
  await view.user.keyboard("{ArrowDown}");
  expect(document.activeElement).toBe(row("q"));
  expect(row("q").getAttribute("aria-selected")).toBe("true");
  await view.user.keyboard("{ArrowLeft}");
  expect(view.container.querySelector('[data-row="b"]')).toBeNull();
  await view.user.keyboard("{ArrowDown}{Alt>}{ArrowUp}{/Alt}");
  expect(ids()).toEqual(["a", "z", "q", "b", "odd"]);
  expect(document.activeElement).toBe(row("z"));
  await view.user.keyboard("g");
  expect((scene().steps[1] as unknown as { start?: unknown }).start).toBeTruthy();
  await view.user.keyboard("{Control>}d{/Control}");
  expect(ids()).toHaveLength(6);
  await view.user.keyboard("{Delete}");
  expect(ids()).toEqual(["a", "z", "q", "b", "odd"]);
  await view.user.keyboard("{End}{ArrowDown}");
  expect(document.activeElement).toBe(field());
  expect(scene().steps.at(-1)).toEqual(STRANGE);
});

test("a new choice asks for the words of its first answer at once", async () => {
  const { view, scene } = await open({ key: "k", cast: [], steps: [{ id: "a", step: WAIT }] } as unknown as SceneContent);
  await view.user.click(view.getByRole("button", { name: "Add another step" }));
  await view.user.click(await view.findByRole("menuitem", { name: "Choice" }));
  // The field of the answer comes from Translation, and takes the keyboard once it stands there.
  await poll(() => document.activeElement?.tagName).toBe("TEXTAREA");
  await view.user.keyboard("Yes!");
  const answers = (scene().steps[1]?.step?.data as { readonly answers: readonly { readonly id: string }[] }).answers;
  expect(answers).toHaveLength(2);
  expect(document.activeElement?.closest("[data-row]")?.getAttribute("data-row")).toBe(`${String(scene().steps[1]?.id)}/${String(answers[0]?.id)}`);
  expect((document.activeElement as HTMLTextAreaElement).value).toBe("Yes!");
});

test("a person writes into an answer, and goes on there with Enter", async () => {
  const { view, scene } = await open(SCENE);
  await view.user.click(view.getAllByText("Write here")[0] ?? view.container);
  expect(document.activeElement).toBe(view.container.querySelector("[role=tree] textarea"));
  expect(view.getByRole("textbox", { name: "Write on at the end" })).toBeTruthy();
  // Nobody was picked to speak: the second Enter answers "Who says this?" with narration, the only answer offered.
  await view.user.keyboard("One{Enter}{Enter}Two{Enter}");
  const inside = scene().steps.filter((step) => step.in?.outcome === "yes");
  expect(inside.map((step) => step.step?.$payload)).toEqual([WAIT.$payload, LINE.$payload, LINE.$payload]);
  await view.user.keyboard("{Escape}");
  expect(view.container.querySelector("[role=tree] textarea")).toBeNull();
});

test("deleting a block somebody works in asks first, and what they type in it lands at the end", async () => {
  const { view, ids, row } = await open(SCENE, false);
  const ada = view.host.live.join({ displayName: "Ada" }, view.documentId, { module: "core.cutscene", state: { selection: { steps: ["b"] } } });
  await view.findByText("Ada is here");
  await view.user.click(row("q"));
  act(() => row("q").focus());
  await view.user.keyboard("{Delete}");
  expect(view.host.confirmations.map((asked) => asked.title)).toEqual(["Ada is working on this. Delete it anyway?"]);
  expect(ids()).toContain("q");
  act(() => ada.leave());

  // Now the other way around: the person types in the answer while somebody deletes the choice.
  await view.user.click(view.getAllByText("Write here")[0] ?? view.container);
  await view.user.keyboard("Half a thought");
  await view.document.handle.flush();
  act(() => {
    view.host.server.edit(view.documentId, (content) => ({ ...(content as SceneContent), steps: (content as SceneContent).steps.filter((step) => step.id !== "q" && step.id !== "b") }));
  });
  await view.document.refresh();
  expect((await view.findAllByText("Half a thought")).length).toBeGreaterThan(0);
  expect(ids()).toHaveLength(4);
  expect(ids().slice(0, 3)).toEqual(["a", "z", "odd"]);
  expect(view.host.toasts).toHaveLength(1);
});

test("deleting a block asks again when a colleague puts a step into it while the question is open", async () => {
  // The first answer waits until the colleague's step is in; every later question is answered with "keep".
  let answer: (yes: boolean) => void = () => undefined;
  const first = new Promise<boolean>((resolve) => {
    answer = resolve;
  });
  let asked = 0;
  // A promise handed back as the answer is taken over by the host's confirm, so the question stays open meanwhile.
  const { view, ids, row } = await open(SCENE, () => (asked++ === 0 ? (first as unknown as boolean) : false));
  await view.user.click(row("q"));
  act(() => row("q").focus());
  await view.user.keyboard("{Delete}");
  expect(view.host.confirmations.map((each) => each.title)).toEqual(["The choice and 1 step in its answers go. Delete them?"]);

  act(() => {
    view.host.server.edit(view.documentId, (content) => ({
      ...(content as SceneContent),
      steps: [...(content as SceneContent).steps, { id: "c", in: { step: "q", outcome: "no" }, step: WAIT }],
    }));
  });
  await view.document.refresh();
  expect(ids()).toContain("c");
  await act(async () => {
    answer(true);
    await first;
  });
  await pass(0);

  // The person said yes to one step inside, not to the colleague's: they are asked again, and keep all of it.
  expect(view.host.confirmations.map((each) => each.title)).toEqual([
    "The choice and 1 step in its answers go. Delete them?",
    "The choice and 2 steps in its answers go. Delete them?",
  ]);
  expect(ids()).toEqual(expect.arrayContaining(["q", "b", "c"]));
});

test("a colleague's step coming in above leaves a field open with what was typed", async () => {
  const { view, row, ids } = await open({ ...SCENE, steps: [{ id: "l1", step: LINE }] });
  await view.user.click(row("l1"));
  act(() => row("l1").focus());
  await view.user.keyboard("{Enter}Half");
  const field = document.activeElement;
  act(() => {
    view.host.server.edit(view.documentId, (content) => ({ ...(content as SceneContent), steps: [{ id: "new", step: WAIT }, ...(content as SceneContent).steps] }));
  });
  await view.document.refresh();
  expect(ids()).toEqual(["new", "l1"]);
  expect(document.activeElement).toBe(field);
  expect((field as HTMLTextAreaElement).value).toBe("Half");
});

test("words that could not be stored stay, say so, and go out again", async () => {
  const { view, field, sent } = await open({ key: "k", cast: [], steps: [] });
  view.host.setAction("core.cutscene.write_texts", () => {
    throw new Error("no network");
  });
  // Nobody was picked to speak: the second Enter answers "Who says this?" with narration, the only answer offered.
  await view.user.type(field(), "Hello{Enter}{Enter}");
  expect(view.getAllByText("Hello").length).toBeGreaterThan(0);
  expect(view.document.handle.saveState.status).not.toBe("saved");
  expect(sent()).not.toEqual([]);
});

test("reading along goes through the scene and takes the answer the player gives", async () => {
  const { view, row } = await open(SCENE);
  await view.user.click(view.getByRole("button", { name: "From the beginning" }));
  expect(row("a").getAttribute("aria-selected")).toBe("true");
  await view.user.click(view.getByRole("button", { name: "Next" }));
  await view.user.click(view.getByRole("button", { name: "Answer 1" }));
  expect(row("b").getAttribute("aria-selected")).toBe("true");
  await view.user.click(view.getByRole("button", { name: "Next" }));
  expect(row("z").getAttribute("aria-selected")).toBe("true");
});

test("a reader gets the whole scene and nothing to change", async () => {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const view = await renderView(entry, { content: SCENE, module: definition, host: createFakeHost({ modules: [definition], role: "VIEWER", user: { username: "reader" } }) });
  expect(view.queryByRole("textbox")).toBeNull();
  expect(view.queryByRole("tree")).toBeNull();
  expect(view.getByRole("list", { name: /^The steps of/ })).toBeTruthy();
});

test("what opens takes the keyboard, and gives it back where it came from", async () => {
  // On a laptop the details stand in the row itself.
  const measured = vi.spyOn(Element.prototype, "getBoundingClientRect").mockReturnValue(new DOMRect(0, 0, 1_000, 700));
  const { view, row } = await open(SCENE);
  const about = view.getByRole("button", { name: "About this scene" });
  await view.user.click(about);
  expect(document.activeElement).toBe(view.getByRole("region", { name: "About this scene" }));
  await view.user.keyboard("{Escape}");
  expect(view.queryByRole("region", { name: "About this scene" })).toBeNull();
  expect(document.activeElement).toBe(about);

  // The note of the marked step is a field in the list too; the menu goes back to the row all the same.
  await view.user.click(row("q"));
  act(() => row("q").focus());
  await view.user.keyboard("i");
  expect(row("q").querySelector("textarea")).not.toBeNull();
  await view.user.click(view.getByRole("button", { name: "What to do with this step" }));
  await view.user.keyboard("{Escape}");
  expect(document.activeElement).toBe(row("q"));
  measured.mockRestore();
});
