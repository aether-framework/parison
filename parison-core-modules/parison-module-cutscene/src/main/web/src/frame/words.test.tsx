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
 * Tests what a person sees and can do when their words meet a colleague, a refusal or a place that is gone.
 *
 * @packageDocumentation
 */

import type { HistorySource, ModuleUiDefinition } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewResult } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, expect, test, vi } from "vitest";

import type { SceneStepJson } from "../api.ts";
import { answersOf, CHOICE } from "../edit/answers.ts";
import definition from "../index.ts";
import { LINE } from "../list/Composer.tsx";
import type { SceneContent } from "../scene/document.ts";
import { heldTranslation, loadTranslation, SCENE_ID, Words } from "./wordsServer.ts";

/** The history the editor gives to the shell's undo keys. */
const shell: { source: HistorySource | null } = vi.hoisted(() => ({ source: null }));
vi.mock(import("@parison/module-sdk"), async (original) => ({ ...(await original()), useHistorySource: (source) => void (shell.source = source) }));

/** What stands where words cannot be read at all. */
const ELSEWHERE = "The words stand in Translation. They cannot be shown here.";

/** The server of the test. */
let words = new Words();

/** The module that translates, as it is shipped. */
let translation: ModuleUiDefinition;

/** The pages of the test, whose clocks run when the test waits. */
const pages: FakeHost[] = [];

/** Whether the test is over, so that no wait still in flight starts another `act`. */
let over = false;

/** The waits that are in flight, which the end of a test lets finish before it takes the page away. */
const running = new Set<Promise<unknown>>();

/**
 * Lets time pass on every page.
 *
 * @param millis - how long
 */
async function pass(millis: number): Promise<void> {
  for (const page of pages) {
    if (over) return;
    await page.clock.advance(millis);
  }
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
  // A poll that runs out of time leaves its last read in flight. That read is awaited when the test ends, as another
  // `act` that starts while it still runs fails every test after it.
  return expect.poll(async () => {
    const wait = pass(100).then(read);
    running.add(wait);
    try {
      return await wait;
    } finally {
      running.delete(wait);
    }
  }, options);
}

/**
 * Waits for a button while time passes on every page, as Translation learns of a change through its clock.
 *
 * @param view - the page
 * @param name - the name of the button
 * @returns the button
 */
async function button(view: Pick<RenderViewResult<unknown>, "queryByRole" | "getByRole">, name: string): Promise<HTMLElement> {
  await poll(() => view.queryByRole("button", { name })).not.toBeNull();
  return view.getByRole("button", { name });
}

/**
 * Waits for a field that shows words while time passes on every page.
 *
 * @param view - the page
 * @param value - the words
 * @returns the field
 */
async function shown(view: Pick<RenderViewResult<unknown>, "queryByDisplayValue" | "getByDisplayValue">, value: string): Promise<HTMLElement> {
  await poll(() => view.queryByDisplayValue(value)).not.toBeNull();
  return view.getByDisplayValue(value);
}

/** The reason the server gives when it refuses. */
const REASON = "This text is not allowed here.";

/**
 * Makes a line.
 *
 * @param id - its id
 * @param place - where it stands; absent for the scene itself
 * @returns the line
 */
function line(id: string, place?: SceneStepJson["in"]): SceneStepJson {
  return { id, ...(place === undefined ? {} : { in: place }), step: { $payload: LINE, version: 1, data: {} } };
}

/** A line, a choice with a line under its first answer, and a last line. */
const SCENE = {
  key: "k",
  cast: [],
  steps: [line("a"), { id: "q", step: { $payload: CHOICE, version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } }, line("b", { step: "q", outcome: "yes" }), line("z")],
} as unknown as SceneContent;

/**
 * Opens the scene.
 *
 * @param content - the scene
 * @param kept - the storage of the browser, as another page left it; a new one when absent
 * @param translated - whether the Translation module is there, or the module to use in its place
 * @returns the view and shorthands for what stands in it
 */
async function open(content: SceneContent = SCENE, kept: Storage | null = null, translated: boolean | ModuleUiDefinition = true) {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const modules = translated === false ? [definition] : [definition, translated === true ? translation : translated];
  const host = createFakeHost({ modules, confirm: true, user: { username: "person" } });
  for (let index = 0; index < (kept?.length ?? 0); index += 1) host.storage?.setItem(kept?.key(index) ?? "", kept?.getItem(kept.key(index) ?? "") ?? "");
  host.setAction("core.cutscene.write_texts", async (input) => words.write(input));
  host.server.add({ id: SCENE_ID, module: "core.cutscene", type: "scene", content });
  words.attach(host);
  pages.push(host);
  const view = await renderView(entry, { content, module: definition, host, reopen: SCENE_ID });
  await pass(0);
  const scene = (): SceneContent => view.content() as SceneContent;
  const row = (key: string): HTMLElement => {
    const found = view.container.querySelector<HTMLElement>(`[data-row="${key}"]`);
    if (found === null) throw new Error(`no row ${key}`);
    return found;
  };
  const end = (): HTMLTextAreaElement => {
    const found = view.container.querySelector<HTMLTextAreaElement>("[data-end] textarea");
    if (found === null) throw new Error("no field at the end");
    return found;
  };
  return {
    view,
    scene,
    row,
    end,
    /**
     * Opens the words of a row.
     *
     * @param key - the row
     * @returns their field
     */
    write: async (key: string): Promise<HTMLTextAreaElement> => {
      const place = row(key).querySelector<HTMLElement>("[data-words]");
      if (place === null) throw new Error(`no words in ${key}`);
      await view.user.click(place);
      // The field of Translation comes up once its words are read.
      await poll(() => within(row(key)).queryByRole("textbox")).not.toBeNull();
      return within(row(key)).getByRole<HTMLTextAreaElement>("textbox");
    },
    /**
     * Lets a colleague change the scene.
     *
     * @param change - what they do to the steps
     */
    colleague: async (change: (steps: readonly SceneStepJson[]) => readonly SceneStepJson[]): Promise<void> => {
      act(() => host.server.edit(view.documentId, (now) => ({ ...(now as SceneContent), steps: change((now as SceneContent).steps) })));
      await view.document.refresh();
    },
  };
}

/**
 * Opens the scene again as a new page does, which knows nothing of the one before but what the browser kept.
 *
 * @param before - the page that is closed
 * @param translated - whether the Translation module is there, or the module to use in its place
 * @returns the new one
 */
async function reopened(before: Awaited<ReturnType<typeof open>>, translated: boolean | ModuleUiDefinition = true): ReturnType<typeof open> {
  const scene = before.scene();
  // A page that is gone hears no answer any more.
  before.view.host.setAction("core.cutscene.write_texts", async () => new Promise(() => undefined));
  globalThis.dispatchEvent(new Event("pagehide"));
  before.view.unmount();
  before.view.host.person.close();
  return open(scene, before.view.host.storage, translated);
}

/**
 * Takes the answer "yes" out of the choice, with what stands under it.
 *
 * @param steps - the steps
 * @returns the steps without it
 */
function withoutYes(steps: readonly SceneStepJson[]): readonly SceneStepJson[] {
  return steps
    .filter((step) => step.in?.outcome !== "yes")
    .map((step) => (step.id === "q" ? ({ ...step, step: { $payload: CHOICE, version: 1, data: { answers: [{ id: "no" }] } } } as unknown as SceneStepJson) : step));
}

beforeAll(async () => {
  translation = await loadTranslation();
});
beforeEach(() => {
  over = false;
  localStorage.clear();
  words = new Words();
  for (const name of ["step.a.text", "step.b.text", "step.q.answer.yes"]) words.put(name, `first ${name}`);
});
afterEach(async () => {
  over = true;
  await Promise.allSettled([...running]);
  cleanup();
  pages.splice(0);
});

test("a colleague's newer words show in the open field, and stay until the person decides for their own", async () => {
  const { view, write, row } = await open();
  await view.findByText("first step.a.text");
  const field = await write("a");
  await view.user.type(field, " and mine");
  act(() => words.put("step.a.text", "theirs", true));
  const mine = await button(view, "Keep mine");
  expect(row("a").textContent).toContain("theirs");
  await view.user.type(field, " more");
  fireEvent.blur(field);
  await pass(700);
  expect(words.rows.get("step.a.text")).toBe("theirs");
  await view.user.click(mine.isConnected ? mine : await button(view, "Keep mine"));
  await poll(() => words.rows.get("step.a.text")).toBe("first step.a.text and mine more");
});

test("undoing a text somebody else changed meanwhile only drops it", async () => {
  const { view, write } = await open();
  await view.findByText("first step.a.text");
  const field = await write("a");
  await view.user.type(field, "!");
  act(() => words.put("step.a.text", "theirs", true));
  await button(view, "Keep mine");
  await view.user.type(field, "{Escape}");
  await act(async () => Promise.resolve(view.document.handle.history.undo()));
  await poll(() => view.queryAllByText("theirs").length).toBeGreaterThan(0);
  expect(words.rows.get("step.a.text")).toBe("theirs");
});

test("the words of an answer are asked about too, and the other ones can be taken", async () => {
  const { view, write } = await open();
  await view.findByText("first step.q.answer.yes");
  await view.user.type(await write("q/yes"), "!");
  act(() => words.put("step.q.answer.yes", "theirs", true));
  await view.user.click(await button(view, "Take the other one"));
  expect((await view.findAllByDisplayValue("theirs")).length + view.queryAllByText("theirs").length).toBeGreaterThan(0);
  expect(words.rows.get("step.q.answer.yes")).toBe("theirs");
});

test("a folded block is copied with the words that were never drawn", async () => {
  const { view, row, scene } = await open();
  await view.user.click(within(row("q")).getByRole("button", { name: "Hide what happens in it" }));
  await view.user.click(row("q"));
  act(() => row("q").focus());
  await view.user.keyboard("{Control>}d{/Control}");
  await poll(() => scene().steps.length).toBe(6);
  const copy = scene().steps.filter((step) => !SCENE.steps.some((old) => old.id === step.id));
  const inner = copy.find((step) => step.in !== undefined);
  const choice = copy.find((step) => step.in === undefined);
  await poll(() => words.rows.get(`step.${inner?.id ?? ""}.text`)).toBe("first step.b.text");
  expect(words.rows.get(`step.${choice?.id ?? ""}.answer.${choice === undefined ? "" : (answersOf(choice)[0]?.id ?? "")}`)).toBe("first step.q.answer.yes");
});

test("a cut whose words cannot be read, because Translation is missing, removes nothing and says so", async () => {
  const { view, row, scene } = await open(SCENE, null, false);
  await view.findAllByText(ELSEWHERE);
  act(() => row("q").focus());
  await view.user.click(row("q"));
  fireEvent.cut(row("q"), { clipboardData: { setData: () => undefined } });
  await poll(() => view.host.toasts.length).toBe(1);
  expect(scene().steps).toHaveLength(4);
});

test("a line a colleague deletes while somebody writes in it comes back with their words", async () => {
  const { view, write, scene, colleague } = await open();
  await view.findByText("first step.a.text");
  await view.user.type(await write("a"), " and mine");
  await colleague((steps) => steps.filter((step) => step.id !== "a"));
  expect(view.getByText("Ada deleted this line while you were writing.")).toBeTruthy();
  expect(view.getByDisplayValue("first step.a.text and mine")).toBeTruthy();
  expect(document.activeElement).not.toBe(document.body);
  await view.user.click(view.getByRole("button", { name: "Bring it back" }));
  expect(scene().steps.map((step) => step.id)).toEqual(["a", "q", "b", "z"]);
  await poll(() => words.rows.get("step.a.text")).toBe("first step.a.text and mine");
  expect(view.queryByText("Texts that need you")).toBeNull();
});

test("an answer a colleague deletes while somebody writes in it comes back where it was", async () => {
  const { view, write, scene, colleague } = await open();
  await view.findByText("first step.q.answer.yes");
  await view.user.type(await write("q/yes"), "!");
  await colleague(withoutYes);
  expect(view.getByText("Ada deleted this line while you were writing.")).toBeTruthy();
  await view.user.click(view.getByRole("button", { name: "Bring it back" }));
  const choice = scene().steps.find((step) => step.id === "q");
  expect(choice === undefined ? [] : answersOf(choice).map((answer) => answer.id)).toEqual(["yes", "no"]);
  await poll(() => words.rows.get("step.q.answer.yes")).toBe("first step.q.answer.yes!");
});

for (const [what, change] of [
  ["the step", (steps: readonly SceneStepJson[]) => steps.filter((step) => step.id !== "q" && step.id !== "b")],
  ["only the answer", withoutYes],
] as const) {
  test(`a line under ${what} a colleague deletes goes to the end of the scene, once`, async () => {
    const { view, row, scene, end, colleague } = await open();
    await view.user.click(row("q/yes/end"));
    await view.user.keyboard("Half a thought");
    const before = scene().steps.length;
    await colleague(change);
    await poll(() => view.host.toasts.length).toBe(1);
    const added = scene().steps.filter((step) => !SCENE.steps.some((old) => old.id === step.id));
    expect(added).toHaveLength(1);
    expect(added[0]?.in).toBeUndefined();
    expect(scene().steps.length).toBeLessThanOrEqual(before);
    expect(end().value).toBe("");
    // Nor does a copy of it come up once the list is drawn anew.
    act(() => view.host.setRole("VIEWER"));
    act(() => view.host.setRole("ADMIN"));
    expect(end().value).toBe("");
    await view.user.type(end(), "{Enter}");
    expect(scene().steps.filter((step) => !SCENE.steps.some((old) => old.id === step.id))).toHaveLength(1);
    await poll(() => words.rows.get(`step.${added[0]?.id ?? ""}.text`)).toBe("Half a thought");
  });
}

test("a refused line says so at rest with the server's reason, and goes out again", async () => {
  const { view, write, row } = await open();
  await view.findByText("first step.a.text");
  words.net = "refuse";
  await view.user.type(await write("a"), "!{Escape}");
  await poll(() => row("a").textContent).toContain(REASON);
  expect(row("a").querySelector("textarea")).toBeNull();
  expect(row("a").textContent).toContain("Not saved yet");
  words.net = "up";
  await view.user.click(within(row("a")).getByRole("button", { name: "Try again" }));
  await poll(() => words.rows.get("step.a.text")).toBe("first step.a.text!");
  await poll(() => row("a").textContent).not.toContain("Not saved yet");
});

test("nothing leaves the field while Japanese is being composed, and Enter only ends the composing", async () => {
  const { view, write, end, scene } = await open();
  await view.findByText("first step.a.text");
  const field = await write("a");
  fireEvent.compositionStart(field);
  fireEvent.change(field, { target: { value: "こんに" } });
  await pass(900);
  expect(words.rows.get("step.a.text")).toBe("first step.a.text");
  fireEvent.keyDown(field, { key: "Enter", isComposing: true, keyCode: 229 });
  expect(field.isConnected).toBe(true);
  fireEvent.change(field, { target: { value: "こんにちは" } });
  fireEvent.compositionEnd(field);
  await poll(() => words.rows.get("step.a.text"), { timeout: patience(3_000) }).toBe("こんにちは");
  act(() => end().focus());
  fireEvent.compositionStart(end());
  fireEvent.change(end(), { target: { value: "さようなら" } });
  fireEvent.keyDown(end(), { key: "Enter", isComposing: true, keyCode: 229 });
  expect(scene().steps).toHaveLength(4);
});

test("sending the words of one line leaves the Japanese being composed in another alone", async () => {
  const { view, write } = await open();
  await view.findByText("first step.a.text");
  words.net = "down";
  await view.user.type(await write("a"), "!{Escape}");
  await pass(100);
  const field = await write("b");
  fireEvent.compositionStart(field);
  fireEvent.change(field, { target: { value: "こんに" } });
  words.net = "up";
  // The retry of the first line goes out through the page's save while the second is still being composed.
  await poll(() => words.rows.get("step.a.text"), { timeout: patience(5_000) }).toBe("first step.a.text!");
  await pass(3_000);
  expect(words.rows.get("step.b.text")).toBe("first step.b.text");
  expect(field.value).toBe("こんに");
  fireEvent.change(field, { target: { value: "こんにちは" } });
  fireEvent.compositionEnd(field);
  await poll(() => words.rows.get("step.b.text"), { timeout: patience(3_000) }).toBe("こんにちは");
});

test("a hundred pasted lines of plain text are all there after Enter", async () => {
  const { view, end, scene } = await open();
  const text = Array.from({ length: 100 }, (_, index) => `Line ${String(index + 1)}`).join("\n");
  await view.user.click(end());
  await view.user.paste(text);
  expect(end().value).toBe(text);
  // Nobody was picked to speak: the second Enter answers "Who says this?" with narration, the only answer offered.
  await view.user.keyboard("{Enter}{Enter}");
  expect(end().value).toBe("");
  const id = scene().steps.at(-1)?.id ?? "";
  await poll(() => words.rows.get(`step.${id}.text`)).toBe(text);
});

test("words of a new line written before Translation loads outlive the page, and are stored once it loads", async () => {
  const first = await open(SCENE, null, heldTranslation(translation, new Promise(() => undefined)));
  await first.view.user.click(first.end());
  // Nobody was picked to speak: the second Enter answers "Who says this?" with narration, the only answer offered.
  await first.view.user.type(first.end(), "Before the bundle{Enter}{Enter}");
  const id = first.scene().steps.at(-1)?.id ?? "";
  expect(first.row(id).textContent).toContain("Before the bundle");
  await pass(30_000);
  await act(async () => first.view.document.handle.flush());
  expect(first.row(id).textContent).toContain("Before the bundle");
  // The step is stored and its words nowhere yet: the page says so, and asks before it closes.
  expect(first.view.document.handle.saveState.status).not.toBe("saved");
  const second = await reopened(first);
  await shown(second.view, "Before the bundle").catch(() => second.view.findByText("Before the bundle"));
  await poll(() => words.rows.get(`step.${id}.text`)).toBe("Before the bundle");
});

test("a line doubled while Translation loads keeps its own words, typed before and after", async () => {
  let release = (): void => undefined;
  const gate = new Promise<void>((done) => (release = done));
  const { view, row, scene, write } = await open(SCENE, null, heldTranslation(translation, gate));
  const first = await write("z");
  act(() => first.focus());
  fireEvent.change(first, { target: { value: "before the double" } });
  fireEvent.keyDown(first, { key: "Escape" });
  await pass(600);
  act(() => row("z").focus());
  fireEvent.click(row("z"));
  fireEvent.keyDown(row("z"), { key: "d", ctrlKey: true });
  const field = await write("z");
  act(() => field.focus());
  fireEvent.change(field, { target: { value: "after the double" } });
  await pass(600);
  act(() => release());
  await pass(3_000);
  await act(async () => view.document.handle.flush());
  await pass(3_000);
  await poll(() => scene().steps.length).toBe(5);
  const copy = scene().steps.find((step) => !SCENE.steps.some((old) => old.id === step.id))?.id ?? "";
  await poll(() => words.rows.get("step.z.text")).toBe("after the double");
  // The copy is made once the words can be read, with what the line holds at that moment.
  expect(words.rows.get(`step.${copy}.text`)).toBe("after the double");
});

test("words of a new line stay in sight and can be copied while Translation never loads", async () => {
  const failed = Promise.reject(new Error("the bundle failed"));
  failed.catch(() => undefined);
  const { view, end, scene, row } = await open(SCENE, null, heldTranslation(translation, failed));
  await view.user.click(end());
  // Nobody was picked to speak: the second Enter answers "Who says this?" with narration, the only answer offered.
  await view.user.type(end(), "No bundle at all{Enter}{Enter}");
  const id = scene().steps.at(-1)?.id ?? "";
  await pass(30_000);
  await act(async () => view.document.handle.flush());
  expect(row(id).textContent).toContain("No bundle at all");
  expect(view.document.handle.saveState.status).not.toBe("saved");
});

test("who loses the right to edit while typing keeps their words in sight", async () => {
  const { view, write, end } = await open();
  await view.findByText("first step.a.text");
  await view.user.type(end(), "Not a line yet");
  words.net = "down";
  await view.user.type(await write("a"), " and mine");
  act(() => view.host.setRole("VIEWER"));
  expect(await shown(view, "first step.a.text and mine")).toBeTruthy();
  expect(view.getByDisplayValue("Not a line yet")).toBeTruthy();
  expect(view.getAllByRole("button", { name: "Copy text" })).toHaveLength(2);
  words.net = "up";
  act(() => view.host.setRole("ADMIN"));
  expect(end().value).toBe("Not a line yet");
  await poll(() => words.rows.get("step.a.text"), { timeout: patience(3_000) }).toBe("first step.a.text and mine");
});

test("a moment without a network does not switch Translation off for the whole scene", async () => {
  const { view } = await open();
  await view.findByText("first step.a.text");
  words.net = "down";
  act(() => words.put("step.a.text", "newer words"));
  expect(await view.findByText("newer words")).toBeTruthy();
  words.net = "up";
  act(() => words.put("step.b.text", "newer words too"));
  expect(await view.findByText("newer words")).toBeTruthy();
  expect(await view.findByText("newer words too")).toBeTruthy();
});

test("a line's own words go into a cut, and nobody is asked about them", async () => {
  const { view, row, scene, write } = await open();
  await view.findByText("first step.a.text");
  await view.user.type(await write("a"), " and mine{Escape}");
  await poll(() => words.rows.get("step.a.text")).toBe("first step.a.text and mine");
  expect(view.queryByRole("button", { name: "Keep mine" })).toBeNull();
  const { length } = scene().steps;
  let clip = "";
  await view.user.click(row("a"));
  fireEvent.cut(row("a"), { clipboardData: { setData: (_: string, text: string) => (clip = text) } });
  await poll(() => scene().steps.length).toBe(length - 1);
  expect(clip).toContain("first step.a.text and mine");
});

test("a line a colleague adds to a folded block goes into the cut with its words", async () => {
  const { view, row, scene, colleague } = await open();
  await view.findByText("first step.a.text");
  await view.user.click(within(row("q")).getByRole("button", { name: "Hide what happens in it" }));
  await colleague((steps) => [...steps, line("c", { step: "q", outcome: "yes" })]);
  act(() => words.put("step.c.text", "words of c", true));
  await view.user.click(row("q"));
  let clip = "";
  const clipboard = vi.spyOn(navigator.clipboard, "writeText").mockImplementation(async (text) => {
    clip = text;
    return Promise.resolve();
  });
  fireEvent.cut(row("q"), { clipboardData: { setData: (_: string, text: string) => (clip = text) } });
  await poll(() => scene().steps.map((step) => step.id)).toEqual(["a", "z"]);
  for (const text of ["first step.b.text", "words of c"]) expect(clip).toContain(text);
  clipboard.mockRestore();
});

test("where Translation is missing, a field says where the words stand and keeps nothing it cannot store", async () => {
  const { view, row } = await open(SCENE, null, false);
  expect((await view.findAllByText(ELSEWHERE)).length).toBeGreaterThan(0);
  expect(row("a").querySelector("textarea")).toBeNull();
});

for (const way of ["field", "shell"] as const) {
  test(`taking two lines back one after the other from the ${way} is no deletion by somebody else`, async () => {
    const { view, end, scene } = await open();
    await view.findByText("first step.a.text");
    words.net = "down";
    // Nobody was picked to speak: the second Enter answers "Who says this?" with narration, the only answer offered.
    for (const text of ["one", "two", "three"]) await view.user.type(end(), `${text}{Enter}${text === "one" ? "{Enter}" : ""}`);
    expect(scene().steps).toHaveLength(7);
    for (const left of [6, 5]) {
      if (way === "field") await view.user.keyboard("{Control>}z{/Control}");
      else act(() => shell.source?.undo());
      await poll(() => scene().steps.length).toBe(left);
      expect(view.queryByText("This line was deleted while you were writing.")).toBeNull();
    }
  });
}

test("words of a deleted line that were stored already are still offered after a reload", async () => {
  const first = await open();
  await first.view.findByText("first step.a.text");
  await first.view.user.type(await first.write("a"), " and mine");
  await poll(() => words.rows.get("step.a.text"), { timeout: patience(3_000) }).toBe("first step.a.text and mine");
  await first.colleague((steps) => steps.filter((step) => step.id !== "a"));
  expect(first.view.getByDisplayValue("first step.a.text and mine")).toBeTruthy();
  const second = await reopened(first);
  expect(second.view.getByDisplayValue("first step.a.text and mine")).toBeTruthy();
  await second.view.user.click(second.view.getByRole("button", { name: "Bring it back" }));
  expect(second.scene().steps.map((step) => step.id)).toContain("a");
  const third = await reopened(second);
  expect(third.view.queryByText("Texts that need you")).toBeNull();
});

test("words an earlier version of the editor could not send are offered to be copied", async () => {
  localStorage.setItem(`parison.cutscene.words:person:project-1:${SCENE_ID}:1-old/step.a.text`, JSON.stringify({ text: "Mine", shown: "", sent: [] }));
  const { view } = await open();
  await view.findByText("first step.a.text");
  expect(await view.findByDisplayValue("Mine")).toBeTruthy();
  expect(view.getByRole("button", { name: "Copy text" })).toBeTruthy();
});

test("the name of somebody new and a note are kept when a colleague deletes their step", async () => {
  const { view, row, colleague } = await open();
  await view.findByText("first step.a.text");
  await view.user.click(row("a"));
  await view.user.click(within(row("a")).getByRole("button", { name: /^Who speaks/ }));
  await view.user.click(await view.findByRole("menuitem", { name: "Somebody new" }));
  await view.user.type(view.getByRole("textbox", { name: "What is their name?" }), "Old Mara");
  await colleague((steps) => steps.filter((step) => step.id !== "a"));
  expect(view.getByText("This name was not taken over.")).toBeTruthy();
  expect(view.getByDisplayValue("Old Mara")).toBeTruthy();
  await view.user.click(view.getByRole("button", { name: "Let it go" }));
  expect(view.queryByText("Texts that need you")).toBeNull();

  await view.user.click(row("z"));
  act(() => row("z").focus());
  await view.user.keyboard("i");
  await view.user.type(view.getByRole("textbox", { name: "Note for colleagues" }), "Slower here");
  await colleague((steps) => steps.filter((step) => step.id !== "z"));
  expect(view.getByText("The step of this note was deleted while you were writing.")).toBeTruthy();
  expect(view.getByDisplayValue("Slower here")).toBeTruthy();
  expect(view.getByRole("button", { name: "Copy text" })).toBeTruthy();
});

test("the place the first kept text is announced in stands there before it", async () => {
  const { view, row, colleague } = await open();
  await view.findByText("first step.a.text");
  const places = view.getAllByRole("status");
  await view.user.click(row("z"));
  act(() => row("z").focus());
  await view.user.keyboard("i");
  await view.user.type(view.getByRole("textbox", { name: "Note for colleagues" }), "Slower here");
  await colleague((steps) => steps.filter((step) => step.id !== "z"));
  await poll(() => places.some((place) => place.isConnected && place.textContent === "Texts that need you")).toBe(true);
});
