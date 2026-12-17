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
 * Tests the questions before the steps, the cast, the fields of a step and what is open or broken, as a person meets
 * them: by the keyboard, beside a colleague who changes the same things, and while something cannot be read.
 *
 * @packageDocumentation
 */

import { defineModule, defineService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { CharacterInfo } from "@parison-api/core.npc";
import { act, cleanup, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, test } from "vitest";

import type { SceneStepJson } from "../api.ts";
import { changeMember, removeMember } from "./cast.ts";
import { changeData } from "../details/kindData.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { removeSteps } from "../edit/steps.ts";
import definition from "../index.ts";
import { CORE_KINDS } from "../scene/coreKinds.ts";
import type { SceneContent } from "../scene/document.ts";

/** The kinds of steps by type. */
const KINDS = new Map(CORE_KINDS.map((kind) => [kind.type, kind]));

/** What the project holds in a test. */
const project = {
  /** The names of the characters by document; one that is not here is deleted. */
  characters: new Map<string, string>(),
  /** Whether the list of the characters cannot be read. */
  unread: false,
  /** The maps with their places, names by id; `null` while reading them fails. */
  maps: new Map<string, Readonly<Record<string, string>>>() as Map<string, Readonly<Record<string, string>>> | null,
};

/** Where every character stood when it was read last, as the real service keeps one object until it changes. */
let read = new Map<string, Loadable<CharacterInfo>>();

/** A list that could not be read. */
const FAILED = { state: "failed", retry: () => undefined } as unknown as Loadable<readonly CharacterInfo[]>;

/** The list of the characters, kept the same way. */
let listed: Loadable<readonly CharacterInfo[]> | null = null;

/**
 * Returns where a character stands.
 *
 * @param id - its document
 * @returns the same object every time
 */
function characterAt(id: string): Loadable<CharacterInfo> {
  const name = project.characters.get(id);
  const now = read.get(id) ?? (name === undefined ? { state: "missing" } : { state: "ready", value: { id, name, nameText: null, face: null, expressions: [], outfits: [] } as unknown as CharacterInfo });
  read.set(id, now);
  return now;
}

/** What every character can do. */
const FIGURE = { state: "ready", value: { animations: [{ key: "wave", name: "Wave" }] } };

/** The Characters module. */
const npc = defineModule({
  id: "core.npc",
  views: [],
  services: [
    defineService("core.npc/characters@1", {
      version: "1.0",
      create: () =>
        ({
          get: characterAt,
          figure: () => FIGURE,
          list: () => (project.unread ? FAILED : (listed ??= { state: "ready", value: [...project.characters.keys()].map((id) => (characterAt(id) as { readonly value: CharacterInfo }).value) })),
          subscribe: () => () => undefined,
        }) as never,
    }),
  ],
});

/** The Maps module. */
const map = defineModule({
  id: "core.map",
  views: [],
  services: [
    defineService("core.map/maps@1", {
      version: "1.1",
      create: () =>
        ({
          maps: async () => (project.maps === null ? Promise.reject(new Error("offline")) : [...project.maps.keys()].map((id) => ({ id, name: id }))),
          map: async (id: string) => (project.maps?.has(id) === true ? { id, name: id, width: 10, height: 10, infinite: false } : null),
          region: async (id: string) => ({ objects: Object.entries(project.maps?.get(id) ?? {}).map(([object, name]) => ({ id: object, object: { name } })) }),
          subscribe: () => () => undefined,
        }) as never,
    }),
  ],
});

/**
 * Makes a step.
 *
 * @param id - its id
 * @param kind - its kind
 * @param data - what it does
 * @param more - its place and everything else
 * @returns the step
 */
function step(id: string, kind: string, data: unknown, more: object = {}): SceneStepJson {
  return { id, ...more, step: { $payload: kind.includes(":") ? kind : `core.cutscene:${kind}`, version: 1, data } };
}

/**
 * Makes a spot at a named place.
 *
 * @param object - the place
 * @returns the spot
 */
function at(object: string): object {
  return { at: "place", location: { map: { document: "Village" }, object } };
}

/** Mira walks, Tom leaves, and a module that is not there lights fireworks. */
const SCENE = {
  key: "k",
  map: { document: "Village" },
  cast: [
    { id: "mira", who: { character: { document: "doc-mira" } } },
    { id: "tom", who: { extra: "Tom" } },
  ],
  steps: [step("go", "walk", { who: "mira", to: at("gate"), pace: 80 }), step("bye", "leave", { who: "tom" }), step("sky", "acme.sky:fireworks", { rockets: 12, who: "mira" })],
} as unknown as SceneContent;

/** A scene nobody has written in yet. */
const EMPTY = { key: "", cast: [], steps: [] } as unknown as SceneContent;

/**
 * Opens a scene beside the Characters and Maps modules.
 *
 * @param content - the scene
 * @param modules - the modules that are turned on
 * @returns the view and shorthands for it
 */
async function open(content: SceneContent, modules = [npc, map]) {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition, ...modules], confirm: true, extensions: { "core.cutscene/steps@1": [] } });
  const view = await renderView(entry, { content, module: definition, host });
  const scene = (): SceneContent => view.content() as SceneContent;
  return {
    view,
    host,
    scene,
    data: (id: string) => scene().steps.find((each) => each.id === id)?.step?.data,
    /**
     * Lets a colleague do an edit, and the person see it.
     *
     * @param edit - what the colleague does
     */
    colleague: async (edit: SceneEdit): Promise<void> => {
      await act(async () => {
        host.server.edit(view.documentId, (now) => edit.apply(now as SceneContent));
        await view.document.refresh();
      });
    },
    /**
     * Opens the details of a step from its row, by the keyboard.
     *
     * @param id - the step
     * @returns the panel with its details
     */
    details: async (id: string): Promise<HTMLElement> => {
      const row = view.container.querySelector<HTMLElement>(`[data-step="${id}"]`);
      await view.user.click(row ?? view.container);
      await view.user.keyboard("i");
      return waitFor(() => {
        const found = view.container.querySelector<HTMLElement>("[data-details]");
        if (found === null) throw new Error("no details");
        return found;
      });
    },
  };
}

beforeEach(() => {
  localStorage.clear();
  read = new Map();
  listed = null;
  project.unread = false;
  project.characters = new Map([["doc-mira", "Mira"], ["doc-jon", "Jon"]]);
  project.maps = new Map<string, Readonly<Record<string, string>>>([
    ["Village", { gate: "Gate", well: "Well" }],
    ["House", { door: "Gate" }],
  ]);
});
afterEach(() => cleanup());

test("an empty scene asks where it plays and who is in it, and both are answered by the keyboard alone", async () => {
  const { view, scene } = await open(EMPTY);
  const where = await view.findByRole("combobox", { name: "Where does it play?" });
  act(() => where.focus());
  await view.user.keyboard("Village{Enter}");
  await waitFor(() => expect((scene() as { readonly map?: unknown }).map).toEqual({ document: "Village" }));
  act(() => view.getByRole("combobox", { name: "Add somebody" }).focus());
  await view.user.keyboard("Old Ben{Enter}");
  await waitFor(() => expect(scene().cast.map((member) => member.who)).toEqual([{ extra: "Old Ben" }]));
  expect(scene().steps).toEqual([]);
  expect(view.queryByRole("button", { name: /to look at|still open/ })).toBeNull();
});

test("maps that cannot be read are never called none, and come with a second try", async () => {
  project.maps = null;
  const { view, scene } = await open(EMPTY);
  expect((await view.findAllByText("The maps could not be loaded. What is stored stays.")).length).toBeGreaterThan(0);
  expect(view.queryByText(/has no map yet/)).toBeNull();
  project.maps = new Map([["Village", {}]]);
  await view.user.click(view.getByRole("button", { name: "Try again" }));
  act(() => view.getByRole("combobox", { name: "Where does it play?" }).focus());
  await view.user.keyboard("Village{Enter}");
  await waitFor(() => expect((scene() as { readonly map?: unknown }).map).toEqual({ document: "Village" }));
});

test("a scene whose modules are off says so and keeps what it holds", async () => {
  const { view, scene, details } = await open(SCENE, []);
  await details("go");
  await view.user.click(await view.findByRole("button", { name: /^1 thing to look at/ }));
  expect((await view.findByRole("dialog", { name: "What to look at" })).textContent).toContain("acme.sky");
  expect(view.queryByText(/not in the project anymore/)).toBeNull();
  expect(scene()).toEqual(SCENE);
});

test("a person who is taken out asks what becomes of their steps, and the one who takes over gets them", async () => {
  const { view, scene, data } = await open(SCENE);
  await view.user.click(view.getByRole("button", { name: /^Who is in it/ }));
  await view.user.click(view.getByRole("button", { name: "Tom" }));
  await view.user.click(view.getByRole("button", { name: "Take Tom out of the scene" }));
  const dialog = await view.findByRole("dialog", { name: "Take Tom out?" });
  expect(dialog.textContent).toContain("Tom is in 1 step");
  act(() => within(dialog).getByRole("combobox", { name: "Their steps" }).focus());
  await view.user.keyboard("{Enter}");
  await view.user.click(await view.findByRole("option", { name: "Mira takes over" }));
  await view.user.click(view.getByRole("button", { name: "Take out" }));
  expect(scene().cast.map((member) => member.id)).toEqual(["mira"]);
  expect(data("bye")).toEqual({ who: "mira" });
  expect(scene().steps).toHaveLength(3);
  await waitFor(() => expect(document.activeElement).toBe(view.getByRole("combobox", { name: "Add somebody" })));
  act(() => void view.document.handle.history.undo());
  await waitFor(() => expect(scene()).toEqual(SCENE));
});

test("somebody a colleague takes out while their fields are open is told, and nothing comes back", async () => {
  const { view, scene, colleague } = await open(SCENE);
  await view.user.click(view.getByRole("button", { name: /^Who is in it/ }));
  await view.user.click(view.getByRole("button", { name: "Tom" }));
  await colleague(removeMember("tom", { steps: "open" }, KINDS));
  expect(await view.findByText("This person was taken out of the scene meanwhile.")).toBeTruthy();
  expect(scene().cast.map((member) => member.id)).toEqual(["mira"]);
});

test("a scene moves with the places of the same name, after the person saw what they choose again", async () => {
  const { view, scene, data } = await open({ ...SCENE, steps: [...SCENE.steps, step("well", "walk", { who: "mira", to: at("well") })] } as SceneContent);
  await view.user.click(view.getByRole("button", { name: /^Where does it play/ }));
  const where = view.getByRole("combobox", { name: "Where does it play?" });
  await waitFor(() => expect(where).toHaveProperty("disabled", false));
  act(() => where.focus());
  await view.user.keyboard("House{Enter}");
  const dialog = await view.findByRole("dialog", { name: "Move the scene to House?" });
  expect(within(dialog).getAllByRole("listitem")).toHaveLength(1);
  expect((scene() as { readonly map?: unknown }).map).toEqual({ document: "Village" });
  await view.user.click(within(dialog).getByRole("button", { name: "Move" }));
  expect(data("go")).toEqual({ who: "mira", to: { at: "place", location: { map: { document: "House" }, object: "door" } }, pace: 80 });
  expect(data("well")).toEqual({ who: "mira" });
  expect(data("sky")).toEqual({ rockets: 12, who: "mira" });
});

test("a number a person types and a place a colleague chooses in the same step both stay", async () => {
  const { view, data, details, colleague } = await open(SCENE);
  const panel = await details("go");
  const pace = within(panel).getByRole("textbox", { name: "Pace" });
  await view.user.clear(pace);
  await view.user.type(pace, "95");
  await colleague(changeData("go", "core.cutscene:walk", { path: ["to"], value: at("well") }));
  expect((pace as HTMLInputElement).value).toBe("95");
  await view.user.tab();
  await waitFor(() => expect(data("go")).toEqual({ who: "mira", to: at("well"), pace: 95 }));
});

test("a step a colleague deletes while a person types in it takes no other step along", async () => {
  const { view, scene, details, colleague } = await open(SCENE);
  const panel = await details("go");
  const pace = within(panel).getByRole("textbox", { name: "Pace" });
  await view.user.clear(pace);
  await view.user.type(pace, "9");
  await colleague(removeSteps(["go"]));
  await view.user.keyboard("7{Enter}");
  expect(scene().steps).toEqual([SCENE.steps[1], SCENE.steps[2]]);
});

test("a step a colleague makes another kind never takes what the form of the old kind held", async () => {
  const { data, details, colleague } = await open(SCENE);
  await details("bye");
  await colleague({ ...removeSteps([]), apply: (now: SceneContent) => ({ ...now, steps: now.steps.map((each) => (each.id === "bye" ? step("bye", "wait", { millis: 500 }) : each)) }) });
  await waitFor(() => expect(document.querySelector("[data-details]")?.textContent).not.toContain("Who?"));
  expect(data("bye")).toEqual({ millis: 500 });
});

test("somebody who may only read from now on sees every field and changes none", async () => {
  const { view, host, scene, details } = await open(SCENE);
  await details("go");
  await act(async () => {
    host.setRole("VIEWER");
    await Promise.resolve();
  });
  const panel = view.container.querySelector<HTMLElement>("[data-details]");
  for (const field of panel?.querySelectorAll<HTMLInputElement>("input, [role=combobox]") ?? []) expect(field.disabled || field.readOnly, field.outerHTML).toBe(true);
  expect(scene()).toEqual(SCENE);
});

test("a step of a module that is not there is explained, can be noted, and stays as it is", async () => {
  const { view, scene, details } = await open(SCENE);
  const panel = await details("sky");
  expect(panel.textContent).toContain("acme.sky");
  expect(panel.textContent).toContain("It stays as it is.");
  await view.user.click(await view.findByRole("button", { name: /to look at/ }));
  expect((await view.findByRole("dialog", { name: "What to look at" })).textContent).toContain("turned off or not installed here");
  expect(scene()).toEqual(SCENE);
});

test("a character who is gone is one thing to look at, and one choice helps everywhere", async () => {
  project.characters.delete("doc-mira");
  const { view, scene } = await open({ ...SCENE, steps: [step("a", "line", { speaker: "mira" }), step("b", "leave", { who: "mira" })] } as SceneContent);
  await view.user.click(await view.findByRole("button", { name: /^1 thing to look at/ }));
  const pane = await view.findByRole("dialog", { name: "What to look at" });
  expect(pane.textContent).toContain("is not in the project anymore");
  await view.user.click(within(pane).getByRole("button", { name: "Go on with a name only" }));
  expect(scene().cast[0]).toEqual({ id: "mira", who: { extra: "Somebody" } });
  await waitFor(() => expect(view.queryByRole("button", { name: /to look at/ })).toBeNull());
});

test("choosing somebody else from the list opens them in the cast with the keyboard in the field", async () => {
  project.characters.delete("doc-mira");
  const { view } = await open(SCENE);
  await view.user.click(await view.findByRole("button", { name: /to look at/ }));
  await view.user.click(within(await view.findByRole("dialog", { name: "What to look at" })).getByRole("button", { name: "Choose somebody else" }));
  await waitFor(() => expect(document.activeElement).toBe(view.getByRole("combobox", { name: "Who this is" })));
});

test("F8 goes to what is open, with the keyboard in the field, and says what is asked", async () => {
  const { view } = await open({ ...SCENE, steps: [step("a", "line", {}), step("b", "walk", { who: "tom" }), step("c", "leave", {})] } as SceneContent);
  expect(await view.findByRole("button", { name: "2 still open" })).toBeTruthy();
  await view.user.keyboard("{F8}");
  await waitFor(() => expect(view.container.querySelector("[data-details]")?.contains(document.activeElement)).toBe(true));
  expect(view.container.querySelector('[data-step="b"]')?.getAttribute("aria-selected")).toBe("true");
  expect(view.getAllByRole("status").some((each) => each.textContent === "Where to?")).toBe(true);
  await view.user.keyboard("{F8}");
  await waitFor(() => expect(view.container.querySelector('[data-step="c"]')?.getAttribute("aria-selected")).toBe("true"));
});

test("what a colleague chose for somebody stands in the field at once", async () => {
  const { view, colleague } = await open(SCENE);
  await view.user.click(view.getByRole("button", { name: /^Who is in it/ }));
  await view.user.click(view.getByRole("button", { name: "Tom" }));
  await colleague(changeMember("tom", "who", { extra: "Thomas" }));
  expect(await view.findByRole("button", { name: "Take Thomas out of the scene" })).toBeTruthy();
});

test("characters that cannot be read are not called missing, and a typed name still works", async () => {
  project.unread = true;
  const { view, scene } = await open(EMPTY);
  expect(await view.findByText("The characters could not be loaded. What is stored stays.")).toBeTruthy();
  act(() => view.getByRole("combobox", { name: "Add somebody" }).focus());
  await view.user.keyboard("Old Ben{Enter}");
  await waitFor(() => expect(scene().cast.map((member) => member.who)).toEqual([{ extra: "Old Ben" }]));
  expect(view.queryByRole("button", { name: /to look at/ })).toBeNull();
});

test("what starts the scene is chosen by the keyboard, and what a colleague chose meanwhile is not mixed into it", async () => {
  const { view, scene, colleague } = await open(SCENE);
  const trigger = (): unknown => (scene() as { readonly trigger?: unknown }).trigger;
  act(() => view.getByRole("button", { name: /^Starts when/ }).focus());
  await view.user.keyboard("{Enter}");
  act(() => view.getByRole("combobox", { name: "What starts the scene" }).focus());
  await view.user.keyboard("{Enter}");
  act(() => view.getByRole("option", { name: "the player talks to somebody" }).focus());
  await view.user.keyboard("{Enter}");
  await waitFor(() => expect(trigger()).toEqual({ kind: "talk" }));
  expect(await view.findByRole("button", { name: /1 still open/ })).toBeTruthy();
  await colleague({ ...removeSteps([]), apply: (now: SceneContent) => ({ ...now, trigger: { kind: "named" } }) as SceneContent });
  expect(await view.findByText(/Your game starts the scene by its key/)).toBeTruthy();
  expect(view.queryByRole("combobox", { name: "Who is talked to" })).toBeNull();
  expect(trigger()).toEqual({ kind: "named" });
});

test.each(CORE_KINDS.map((kind) => kind.type))("the fields of %s open for a step without any data and write nothing by themselves", async (type) => {
  const content = { ...SCENE, steps: [step("one", type, {}), step("two", type, { later: 1 })] } as SceneContent;
  const { view, scene, details } = await open(content);
  expect((await details("one")).textContent).not.toContain("The fields of this step cannot be shown");
  await details("two");
  await act(async () => Promise.resolve());
  expect(scene()).toEqual(content);
  expect(view.container.querySelector("[data-details]")).not.toBeNull();
});

test("what somebody can do is offered, and an open field is asked by its name without being called a mistake", async () => {
  const { view, data, details } = await open({ ...SCENE, steps: [step("one", "act", { who: "mira" }), step("two", "sound-start", {})] } as SceneContent);
  const panel = await details("one");
  act(() => within(panel).getByRole("combobox", { name: /^What/ }).focus());
  await view.user.keyboard("Wave{Enter}");
  await waitFor(() => expect(data("one")).toEqual({ who: "mira", action: "wave" }));
  const sound = await details("two");
  expect(sound.textContent).toContain("Sound?");
  expect(sound.textContent).not.toMatch(/Required|Fill this in/);
});
