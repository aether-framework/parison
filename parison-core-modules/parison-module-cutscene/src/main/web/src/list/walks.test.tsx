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
 * Walks through the list as a person writing a scene does, with the things that go wrong on a real day: a deleted line
 * wanted back, Escape in the middle of a sentence, a second tab, a character that is gone, a project imported twice and
 * a colleague writing at the same time.
 *
 * @packageDocumentation
 */

import { defineModule, defineService } from "@parison/module-sdk";
import type { ModuleUiDefinition } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, expect, test, vi } from "vitest";

import type { SceneStepJson } from "../api.ts";
import { CHOICE } from "../edit/answers.ts";
import definition from "../index.ts";
import type { SceneContent } from "../scene/document.ts";
import { loadTranslation, SCENE_ID, Words } from "../frame/wordsServer.ts";
import TIMELINE from "../../../../test/resources/replay/timeline.json";
import { LINE } from "./Composer.tsx";

/** The server of the test. */
let words = new Words();

/** The module that translates, as it is shipped. */
let translation: ModuleUiDefinition;

/** The pages of the test, whose clocks run when the test waits. */
const pages: FakeHost[] = [];

/** The scenes each write of words was meant for. */
let written: string[] = [];

/** What the Characters module says of a deleted character, the same object every time as the real service keeps it. */
const MISSING = { state: "missing" };

/** The list of characters, empty. */
const NOBODY = { state: "ready", value: [] };

/** A Characters module in which every character was deleted. */
const npc = defineModule({
  id: "core.npc",
  views: [],
  services: [
    defineService("core.npc/characters@1", {
      version: "1.0",
      create: () => ({ get: () => MISSING, figure: () => MISSING, list: () => NOBODY, subscribe: () => () => undefined }) as never,
    }),
  ],
});

/**
 * Lets time pass on every page.
 *
 * @param millis - how long
 */
async function pass(millis: number): Promise<void> {
  for (const page of pages) await page.clock.advance(millis);
}

/**
 * Waits until something holds while time passes on every page.
 *
 * @param read - reads what is checked
 * @returns the assertion
 */
function poll<T>(read: () => T) {
  return expect.poll(async () => {
    await pass(100);
    return read();
  });
}

/**
 * Makes a step.
 *
 * @param id - its id
 * @param payload - its type
 * @param data - what it does
 * @param place - where it stands; absent for the scene itself
 * @returns the step
 */
function step(id: string, payload: string, data: unknown = {}, place?: SceneStepJson["in"]): SceneStepJson {
  return { id, ...(place === undefined ? {} : { in: place }), step: { $payload: payload, version: 1, data } } as SceneStepJson;
}

/** A line, a choice with a line under its first answer, and a last line. */
const SCENE = {
  key: "k",
  cast: [],
  steps: [step("a", LINE), step("q", CHOICE, { answers: [{ id: "yes" }, { id: "no" }] }), step("b", LINE, {}, { step: "q", outcome: "yes" }), step("z", LINE)],
} as unknown as SceneContent;

/**
 * A scene with every kind of step, in the shape the server's own timing example was worked out for.
 *
 * @returns the scene
 */
function timed(): SceneContent {
  const core = (id: string, type: string, data: object = {}, place?: SceneStepJson["in"]): SceneStepJson => step(id, `core.cutscene:${type}`, data, place);
  const steps = [
    core("free", "walk", { who: "mira" }),
    core("look", "camera"),
    core("pay", "change"),
    core("ring", "sound-start"),
    core("music", "sound-start"),
    core("then", "memory"),
    core("stroll", "walk", { who: "jon" }, { step: "then", outcome: "inside" }),
    core("ask", "choice", { answers: [{ id: "stay" }, { id: "go" }] }),
    core("stays", "wait", { millis: 250 }, { step: "ask", outcome: "stay" }),
    core("goes", "line", {}, { step: "ask", outcome: "go" }),
    core("line", "line"),
    core("hidden", "walk", { who: "bo" }),
    core("never", "wait", { millis: 9_000 }),
    step("dance", "acme.sky:dance"),
    core("if", "if"),
    core("walk", "walk", { who: "jon" }),
    core("end", "end"),
    core("behind", "camera"),
  ];
  return { key: "k", cast: [], steps } as unknown as SceneContent;
}

/** How the page is opened. */
interface Opening {
  /** The browser storage another page left. */
  readonly kept?: Storage | null;
  /** The id of the scene document. */
  readonly id?: string;
  /** The modules besides this one. */
  readonly modules?: readonly ModuleUiDefinition[];
  /** What the server answers when it is asked for the timing; it is not asked to when absent. */
  readonly replay?: unknown;
  /** The role of the person, an editor when absent. */
  readonly role?: "VIEWER";
}

/**
 * Opens a scene.
 *
 * @param content - the scene
 * @param opening - how
 * @returns the view and shorthands
 */
async function open(content: SceneContent = SCENE, opening: Opening = {}) {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const id = opening.id ?? SCENE_ID;
  const host = createFakeHost({ modules: [definition, translation, ...(opening.modules ?? [])], confirm: true, user: { username: "person" }, ...(opening.role === undefined ? {} : { role: opening.role }) });
  const kept = opening.kept ?? null;
  for (let index = 0; index < (kept?.length ?? 0); index += 1) host.storage?.setItem(kept?.key(index) ?? "", kept?.getItem(kept.key(index) ?? "") ?? "");
  host.setAction("core.cutscene.write_texts", async (input) => {
    written.push((input as { readonly scene: string }).scene);
    return words.write(input);
  });
  if (opening.replay !== undefined) host.setAction("core.cutscene.replay", () => opening.replay);
  host.server.add({ id, module: "core.cutscene", type: "scene", content });
  words.attach(host);
  pages.push(host);
  const view = await renderView(entry, { content, module: definition, host, reopen: id });
  await pass(0);
  const scene = (): SceneContent => view.content() as SceneContent;
  const ids = (): readonly string[] => scene().steps.map((each) => each.id);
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
  const rest = async (key: string): Promise<void> => {
    await view.user.click(row(key));
    act(() => row(key).focus());
  };
  return {
    view,
    host,
    scene,
    ids,
    row,
    end,
    rest,
    /**
     * Opens the words of a row.
     *
     * @param key - the row
     * @returns their field
     */
    write: async (key: string): Promise<HTMLTextAreaElement> => {
      await rest(key);
      await view.user.keyboard("{Enter}");
      await poll(() => within(row(key)).queryByRole("textbox")).not.toBeNull();
      return within(row(key)).getByRole<HTMLTextAreaElement>("textbox");
    },
    /** Takes the last change back, as the shell's undo does. */
    undo: async (): Promise<void> => {
      await act(async () => {
        await view.document.handle.history.undo();
      });
      await pass(300);
    },
  };
}

beforeAll(async () => {
  translation = await loadTranslation();
});
beforeEach(() => {
  localStorage.clear();
  words = new Words();
  written = [];
  for (const name of ["step.a.text", "step.b.text", "step.q.answer.yes"]) words.put(name, `first ${name}`);
});
afterEach(() => {
  cleanup();
  pages.splice(0);
});

test("a line with words deleted and wanted back comes back with them, and nothing is written over", async () => {
  const page = await open();
  await page.rest("a");
  await page.view.user.keyboard("{Delete}");
  expect(page.ids()).not.toContain("a");
  await page.undo();
  expect(page.ids()).toContain("a");
  await poll(() => page.row("a").textContent).toContain("first step.a.text");
  expect(words.rows.get("step.a.text")).toBe("first step.a.text");
  expect(words.replaced).toEqual([]);
});

test("a reader reads what each line says, under who says it", async () => {
  const page = await open(SCENE, { role: "VIEWER" });
  await poll(() => page.view.container.textContent).toContain("first step.a.text");
  expect(page.view.container.querySelector("textarea")).toBeNull();
  expect(words.replaced).toEqual([]);
});

test("deleting a choice names what goes once, and one undo brings it back with the words of its answers and lines", async () => {
  const page = await open();
  await page.rest("q");
  await page.view.user.keyboard("{Delete}");
  expect(page.host.confirmations.map((asked) => asked.title)).toEqual(["The choice and 1 step in its answers go. Delete them?"]);
  expect(page.ids()).toEqual(["a", "z"]);
  await page.undo();
  expect(page.ids()).toEqual(["a", "q", "b", "z"]);
  await poll(() => page.row("b").textContent).toContain("first step.b.text");
  await poll(() => page.row("q/yes").textContent).toContain("first step.q.answer.yes");
  expect(words.replaced).toEqual([]);
});

test("a step without anything in it is deleted at once, without a question", async () => {
  const page = await open();
  await page.rest("z");
  await page.view.user.keyboard("{Delete}");
  expect(page.host.confirmations).toEqual([]);
  expect(page.ids()).toEqual(["a", "q", "b"]);
});

test("Escape in a half-typed line rests the row and keeps every word typed", async () => {
  const page = await open();
  const field = await page.write("a");
  await page.view.user.type(field, " and more");
  await page.view.user.keyboard("{Escape}");
  expect(page.row("a").querySelector("textarea")).toBeNull();
  expect(document.activeElement).toBe(page.row("a"));
  await poll(() => words.rows.get("step.a.text")).toBe("first step.a.text and more");
});

test("Escape in a half-typed new line leaves it in its field, and the page does not claim it is stored", async () => {
  const page = await open();
  await page.view.user.click(page.end());
  await page.view.user.keyboard("Half a line{Escape}");
  expect(page.end().value).toBe("Half a line");
  expect(page.view.getByText("Not in the scene yet. Enter adds it.")).toBeTruthy();
  expect(page.ids()).toEqual(["a", "q", "b", "z"]);
  // While the words are no line, the shell asks before the page is closed or reloaded.
  expect(page.view.document.handle.saveState.status).toBe("pending");
  await page.rest("z");
  await page.view.user.keyboard("{Delete}");
  await page.undo();
  expect(page.end().value).toBe("Half a line");
});

test("a line the person adds in a second tab stays, and what this tab typed becomes one line after it", async () => {
  const page = await open();
  await page.view.user.click(page.end());
  await page.view.user.keyboard("Mine");
  words.put("step.t2.text", "From the other tab");
  act(() => page.host.server.edit(page.view.documentId, (now) => ({ ...(now as SceneContent), steps: [...(now as SceneContent).steps, step("t2", LINE)] }), { username: "person", displayName: "Person" }));
  await page.view.document.refresh();
  expect(page.end().value).toBe("Mine");
  act(() => page.end().focus());
  // Nobody was picked to speak, so the second Enter answers "Who says this?" with narration, the only answer offered.
  await page.view.user.keyboard("{Enter}{Enter}");
  const ids = page.ids();
  expect(ids.slice(0, 5)).toEqual(["a", "q", "b", "z", "t2"]);
  expect(ids).toHaveLength(6);
  await poll(() => [...words.rows.values()].filter((text) => text === "Mine")).toHaveLength(1);
  await poll(() => page.row("t2").textContent).toContain("From the other tab");
  expect(page.end().value).toBe("");
});

test("a line of a character deleted yesterday keeps its words, says who is gone, and can be written on", async () => {
  const content = { ...SCENE, cast: [{ id: "mira", who: { character: { document: "doc-mira" } } }], steps: [step("a", LINE, { speaker: "mira" })] } as unknown as SceneContent;
  const page = await open(content, { modules: [npc] });
  await poll(() => page.row("a").textContent).toContain("A character that is gone or hidden from you");
  expect(page.row("a").textContent).toContain("first step.a.text");
  const field = await page.write("a");
  await page.view.user.type(field, "!");
  await page.view.user.keyboard("{Enter}");
  await poll(() => words.rows.get("step.a.text")).toBe("first step.a.text!");
  expect(page.scene().cast).toHaveLength(1);
  expect(page.scene().steps[0]?.step?.data).toEqual({ speaker: "mira" });
});

test("a scene imported a second time shows none of the first one's words and writes only its own", async () => {
  const page = await open(SCENE, { id: "scene-2" });
  await poll(() => page.row("a").textContent).toContain("Nobody wrote this line yet");
  expect(page.view.container.textContent).not.toContain("first step");
  const field = await page.write("a");
  await page.view.user.type(field, "Copy's own");
  await page.view.user.keyboard("{Escape}");
  await poll(() => written).toContain("scene-2");
  expect(written.every((scene) => scene === "scene-2")).toBe(true);
});

test("a choice inserted while a colleague appends a line moves nothing, and the colleague's line still plays", async () => {
  const page = await open();
  await page.rest("a");
  await page.view.user.keyboard("{Control>}{Enter}{/Control}");
  const between = page.view.container.querySelector<HTMLElement>("[role=tree] textarea");
  expect(document.activeElement).toBe(between);
  // The colleague appends a line at the end while the menu is open.
  act(() => page.host.server.edit(page.view.documentId, (now) => ({ ...(now as SceneContent), steps: [...(now as SceneContent).steps, step("c", LINE)] })));
  await page.view.document.refresh();
  await page.view.user.click(within(between?.closest("[role=treeitem]") as HTMLElement).getByRole("button", { name: "Add another step" }));
  await page.view.user.click(await page.view.findByRole("menuitem", { name: "Choice" }));
  const top = page.scene().steps.filter((each) => each.in === undefined).map((each) => each.id);
  expect(top).toHaveLength(5);
  expect(top[0]).toBe("a");
  expect(top.slice(2)).toEqual(["q", "z", "c"]);
  expect(page.scene().steps.find((each) => each.id === top[1])?.step?.$payload).toBe(CHOICE);
  await poll(() => document.activeElement?.closest("[data-row]")?.getAttribute("data-row")?.startsWith(`${String(top[1])}/`)).toBe(true);
});

test("Shift+Enter writes a new line above the step, Ctrl+Enter below it", async () => {
  const page = await open();
  await page.rest("z");
  await page.view.user.keyboard("{Shift>}{Enter}{/Shift}Above{Enter}{Enter}{Escape}");
  await page.rest("a");
  await page.view.user.keyboard("{Control>}{Enter}{/Control}Below{Enter}");
  const top = page.scene().steps.filter((each) => each.in === undefined).map((each) => each.id);
  expect(top).toHaveLength(5);
  expect([top[0], top[2], top[4]]).toEqual(["a", "q", "z"]);
  await poll(() => words.rows.get(`step.${String(top[1])}.text`)).toBe("Below");
  await poll(() => words.rows.get(`step.${String(top[3])}.text`)).toBe("Above");
});

test("a memory is added from the menu, and a slash in an empty field opens everything that can be added", async () => {
  const page = await open();
  await page.view.user.click(page.view.getAllByRole("button", { name: "Add another step" }).at(-1) ?? page.view.container);
  await page.view.user.click(await page.view.findByRole("menuitem", { name: "A memory" }));
  expect(page.scene().steps.at(-1)?.step?.$payload).toBe("core.cutscene:memory");
  await page.view.user.click(page.end());
  await page.view.user.keyboard("/");
  expect(await page.view.findByRole("dialog", { name: "What happens next?" })).toBeTruthy();
  expect(page.end().value).toBe("");
});

test("the keys alone walk into an \"if\", through both of its ways, and write in it", async () => {
  const content = { ...SCENE, steps: [step("a", LINE), step("w", "core.cutscene:if", {}), step("t", LINE, {}, { step: "w", outcome: "then" }), step("z", LINE)] } as unknown as SceneContent;
  const page = await open(content);
  await page.rest("a");
  await page.view.user.keyboard("{ArrowDown}{ArrowDown}");
  expect(document.activeElement?.textContent).toContain("If it holds");
  await page.view.user.keyboard("{ArrowDown}");
  expect(document.activeElement).toBe(page.row("t"));
  await page.view.user.keyboard("{ArrowDown}{ArrowDown}");
  expect(document.activeElement?.textContent).toContain("Otherwise");
  await page.view.user.keyboard("{ArrowDown}{Enter}In the other case{Enter}{Enter}");
  expect(page.scene().steps.filter((each) => each.in?.outcome === "else")).toHaveLength(1);
  await page.view.user.keyboard("{Escape}");
  await page.rest("w");
  await page.view.user.keyboard("{ArrowLeft}");
  expect(page.view.container.querySelector('[data-row="t"]')).toBeNull();
  await page.view.user.keyboard("{ArrowRight}");
  expect(page.row("t")).toBeTruthy();
});


test("P on a resting row plays from that step through the preview's clock, and Space pauses it", async () => {
  const page = await open(timed(), { replay: TIMELINE });
  await poll(() => page.view.queryByText("Working out the timing …")).toBeNull();
  await page.rest("line");
  await page.view.user.keyboard("p");
  expect(page.view.getByRole("button", { name: /^(Pause|Go on)$/ })).toBeTruthy();
  expect(page.row("line").getAttribute("aria-selected")).toBe("true");
  expect(document.activeElement).toBe(page.row("line"));
  await page.view.user.keyboard(" ");
  expect(page.view.getByRole("button", { name: "Play" })).toBeTruthy();
  expect(page.host.toasts).toEqual([]);
  await page.view.user.keyboard(" ");
  expect(page.view.getByRole("button", { name: /^(Pause|Go on)$/ })).toBeTruthy();
});

test("while the scene plays, the row being played says so, and pausing takes that away again", async () => {
  const page = await open(timed(), { replay: TIMELINE });
  await poll(() => page.view.queryByText("Working out the timing …")).toBeNull();
  await page.rest("line");
  expect(page.row("line").getAttribute("aria-current")).toBeNull();
  await page.view.user.keyboard("p");
  expect(page.row("line").getAttribute("aria-current")).toBe("step");
  await page.view.user.keyboard(" ");
  expect(page.row("line").getAttribute("aria-current")).toBeNull();
});

test("words typed while the scene plays stay in their field with the keyboard, and Enter makes them a line", async () => {
  const page = await open(timed(), { replay: TIMELINE });
  await poll(() => page.view.queryByText("Working out the timing …")).toBeNull();
  await page.rest("line");
  await page.view.user.keyboard("p{Control>}{Enter}{/Control}While it plays");
  const field = document.activeElement as HTMLTextAreaElement;
  expect(field.value).toBe("While it plays");
  await pass(4_000);
  expect(document.activeElement).toBe(field);
  expect(field.value).toBe("While it plays");
  await page.view.user.keyboard("{Enter}{Enter}");
  await poll(() => [...words.rows.values()]).toContain("While it plays");
});

test("words without a speaker ask who says them, offer the last two speakers and narration, and are never given to anybody unasked", async () => {
  const cast = [{ id: "c1", who: { extra: "Mira" } }, { id: "c2", who: { extra: "Tom" } }, { id: "c3", who: { extra: "Ben" } }];
  const content = { ...SCENE, cast, steps: [step("a", LINE, { speaker: "c3" }), step("b", LINE, { speaker: "c1" }), step("c", LINE, { speaker: "c2" })] } as unknown as SceneContent;
  const page = await open(content);
  expect(page.view.getAllByRole("button", { name: "Who speaks: Nobody yet" }).length).toBeGreaterThan(0);
  await page.view.user.click(page.end());
  await page.view.user.keyboard("Hello{Enter}");
  expect(page.ids()).toEqual(["a", "b", "c"]);
  const asked = page.view.getByRole("group", { name: "Who says this?" });
  expect(within(asked).getAllByRole("button").map((each) => each.textContent)).toEqual(["Tom", "Mira", "As narration"]);
  expect(document.activeElement).toBe(within(asked).getByRole("button", { name: "Tom" }));
  expect(page.end().value).toBe("Hello");
  await page.view.user.keyboard("{Escape}");
  expect(page.view.queryByRole("group", { name: "Who says this?" })).toBeNull();
  expect(document.activeElement).toBe(page.end());
  expect(page.end().value).toBe("Hello");
  await page.view.user.keyboard("{Enter}");
  await page.view.user.click(page.view.getByRole("button", { name: "Mira" }));
  expect(page.scene().steps.at(-1)?.step?.data).toEqual({ speaker: "c1" });
  expect(document.activeElement).toBe(page.end());
  expect(page.end().value).toBe("");
  await page.view.user.keyboard("Again{Enter}");
  expect(page.scene().steps.at(-1)?.step?.data).toEqual({ speaker: "c1" });
  await poll(() => [...words.rows.values()].filter((text) => text === "Hello" || text === "Again")).toHaveLength(2);
});

/** Three "if"s one inside the other, a choice inside the third with a line in its first answer, and a last line. */
const DEEP = {
  key: "k",
  cast: [],
  steps: [
    step("s1", "core.cutscene:if"),
    step("s2", "core.cutscene:if", {}, { step: "s1", outcome: "then" }),
    step("s3", "core.cutscene:if", {}, { step: "s2", outcome: "then" }),
    step("s4", CHOICE, { answers: [{ id: "yes" }, { id: "no" }] }, { step: "s3", outcome: "then" }),
    step("s5", LINE, {}, { step: "s4", outcome: "yes" }),
    step("z", LINE),
  ],
} as unknown as SceneContent;

test("a choice deeper than three levels opens on its own with the path above it, and the keys go in and back out", async () => {
  const page = await open(DEEP);
  expect(page.view.container.querySelector('[data-row="s5"]')).toBeNull();
  await page.rest("s4");
  await page.view.user.keyboard("{ArrowRight}");
  const tree = page.view.getByRole("tree", { name: /^Steps of block 4/ });
  const path = page.view.getByRole("navigation", { name: "Where you are" });
  expect(path.textContent).toContain("If it holds");
  expect(path.querySelector("[aria-current=location]")?.textContent).toContain("4");
  expect(document.activeElement).toBe(page.row("s4"));
  expect(within(tree).getAllByRole("treeitem")[0]?.getAttribute("aria-level")).toBe("1");
  expect(page.view.container.querySelector('[data-row="z"]')).toBeNull();
  await page.view.user.keyboard("{ArrowDown}{ArrowDown}");
  expect(document.activeElement).toBe(page.row("s5"));
  await page.view.user.keyboard("{ArrowLeft}{ArrowLeft}");
  expect(document.activeElement).toBe(page.row("s4"));
  await page.view.user.keyboard("{ArrowLeft}");
  expect(page.row("s4").getAttribute("aria-expanded")).toBe("false");
  expect(page.view.getByRole("navigation", { name: "Where you are" })).toBeTruthy();
  await page.view.user.keyboard("{ArrowLeft}");
  expect(page.view.queryByRole("navigation", { name: "Where you are" })).toBeNull();
  expect(document.activeElement).toBe(page.row("s4"));
  expect(page.row("z")).toBeTruthy();
});

test("words typed while a deep block is opened and left again stay, and land where they were begun", async () => {
  const page = await open(DEEP);
  await page.view.user.click(page.end());
  await page.view.user.keyboard("At the end");
  await page.view.user.click(within(page.row("s4")).getByRole("button", { name: "Open on its own" }));
  expect(page.view.getByRole("navigation", { name: "Where you are" })).toBeTruthy();
  expect(page.end().value).toBe("At the end");
  await page.rest("s5");
  await page.view.user.keyboard("{Control>}{Enter}{/Control}Deep words");
  await page.view.user.click(page.view.getByRole("button", { name: "Back out of this block" }));
  const field = [...page.view.container.querySelectorAll<HTMLTextAreaElement>("[role=tree] textarea")].find((each) => each.value === "Deep words");
  expect(field).toBeDefined();
  act(() => field?.focus());
  await page.view.user.keyboard("{Enter}{Enter}");
  const added = page.scene().steps.filter((each) => !DEEP.steps.some((old) => old.id === each.id));
  expect(added.map((each) => each.in)).toEqual([{ step: "s4", outcome: "yes" }]);
  await poll(() => words.rows.get(`step.${added[0]?.id ?? ""}.text`)).toBe("Deep words");
  expect(page.end().value).toBe("At the end");
});

/**
 * Drags a row by its grip over another row.
 *
 * @param page - the opened scene
 * @param from - the row dragged
 * @param to - the row under the pointer
 * @param share - how far down that row the pointer is, from 0 to 1
 * @param finish - whether the pointer lets go, Escape is pressed first, or the drag goes on
 * @returns whether pressing the grip left the keyboard where it was
 */
async function drag(page: Awaited<ReturnType<typeof open>>, from: string, to: string, share: number, finish: "drop" | "escape" | "hold" = "drop"): Promise<boolean> {
  const grip = page.row(from).querySelector<HTMLElement>("[data-grip]");
  if (grip === null) throw new Error(`no grip on ${from}`);
  const target = page.row(to);
  vi.spyOn(target, "getBoundingClientRect").mockReturnValue({ top: 100, bottom: 140, height: 40, left: 0, right: 300, width: 300, x: 0, y: 100, toJSON: () => ({}) });
  const kept = !fireEvent.mouseDown(grip, { button: 0 });
  act(() => {
    fireEvent.pointerDown(grip, { button: 0, clientX: 10, clientY: 10 });
  });
  act(() => {
    fireEvent.pointerMove(target, { clientX: 20, clientY: 100 + share * 40 });
  });
  if (finish === "escape") act(() => void fireEvent.keyDown(window, { key: "Escape" }));
  if (finish !== "hold") act(() => void fireEvent.pointerUp(target, { clientX: 20, clientY: 100 + share * 40 }));
  await pass(0);
  return kept;
}

/**
 * Returns what the label beside the pointer says while dragging.
 *
 * @param page - the opened scene
 * @returns the words, or `null` when there is no label
 */
function dragLabel(page: Awaited<ReturnType<typeof open>>): string | null {
  return page.view.container.ownerDocument.querySelector("[data-drag]")?.textContent ?? null;
}

test("a row dragged by its grip shows the slot, says where it lands, lands there in one change, and one undo takes it back", async () => {
  const page = await open();
  await drag(page, "a", "z", 0.9, "hold");
  expect(dragLabel(page)).toBe("after 4");
  expect(page.row("z").getAttribute("data-drop")).toBe("below");
  act(() => void fireEvent.pointerUp(page.row("z"), { clientX: 20, clientY: 136 }));
  await pass(0);
  expect(page.ids()).toEqual(["q", "b", "z", "a"]);
  expect(page.row("z").hasAttribute("data-drop")).toBe(false);
  expect(dragLabel(page)).toBeNull();
  await page.undo();
  expect(page.ids()).toEqual(["a", "q", "b", "z"]);
  await poll(() => page.row("q/yes").textContent).toContain("first step.q.answer.yes");
  await drag(page, "a", "q/yes", 0.5, "hold");
  expect(dragLabel(page)).toBe("into: first step.q.answer.yes");
  act(() => void fireEvent.keyDown(window, { key: "Escape" }));
  await drag(page, "a", "z", 0.5);
  expect(page.ids()).toEqual(["q", "b", "z", "a"]);
  expect(page.scene().steps.at(-1)?.start).toEqual({ with: "z" });
});

test("Escape while dragging changes nothing, and letting go where a row may not go changes nothing and says why", async () => {
  const page = await open();
  await page.rest("q");
  await drag(page, "q", "q/yes", 0.5, "hold");
  expect(dragLabel(page)).toBe("A step cannot lie in itself.");
  act(() => void fireEvent.keyDown(window, { key: "Escape" }));
  expect(dragLabel(page)).toBeNull();
  act(() => void fireEvent.pointerUp(page.row("z"), { clientX: 20, clientY: 136 }));
  await pass(0);
  expect(page.ids()).toEqual(["a", "q", "b", "z"]);
  expect(page.row("q").getAttribute("aria-selected")).toBe("true");
  await drag(page, "a", "z", 0.9, "escape");
  expect(page.ids()).toEqual(["a", "q", "b", "z"]);
  await drag(page, "q", "b", 0.9);
  expect(page.ids()).toEqual(["a", "q", "b", "z"]);
  expect(JSON.stringify(page.host.toasts)).toContain("A step cannot lie in itself.");
});

test("rows dragged while words are being written keep the words, the field and the keyboard", async () => {
  const page = await open();
  const field = await page.write("b");
  await page.view.user.keyboard(" more");
  expect(await drag(page, "a", "z", 0.9)).toBe(true);
  expect(await drag(page, "b", "q/no", 0.5)).toBe(true);
  expect(page.scene().steps.find((each) => each.id === "b")?.in).toEqual({ step: "q", outcome: "no" });
  const now = within(page.row("b")).getByRole<HTMLTextAreaElement>("textbox");
  expect(now).toBe(field);
  expect(now.value).toBe("first step.b.text more");
  expect(document.activeElement).toBe(now);
  await page.view.user.keyboard("{Enter}");
  await poll(() => words.rows.get("step.b.text")).toBe("first step.b.text more");
});

test("a drag moves the marked steps that stand as rows, never one hidden in a folded block", async () => {
  const page = await open();
  await page.rest("b");
  await page.view.user.keyboard("{Control>}");
  await page.view.user.click(page.row("a"));
  await page.view.user.keyboard("{/Control}");
  await page.view.user.click(within(page.row("q")).getByRole("button", { name: "Hide what happens in it" }));
  expect(page.view.container.querySelector('[data-row="b"]')).toBeNull();
  expect(page.row("a").getAttribute("aria-selected")).toBe("true");

  // Only what the person sees goes: the line folded away in the choice stays in its answer.
  expect(await drag(page, "a", "z", 0.9)).toBe(true);
  expect(page.ids().filter((id) => id !== "b")).toEqual(["q", "z", "a"]);
  expect(page.scene().steps.find((each) => each.id === "b")?.in).toEqual({ step: "q", outcome: "yes" });
});
