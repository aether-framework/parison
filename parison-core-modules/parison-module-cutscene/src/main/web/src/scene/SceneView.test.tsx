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
 * Tests the view of a scene through its screen: every step is told in words, and what is damaged or belongs to a module
 * that is off takes nothing else with it.
 *
 * @packageDocumentation
 */

import { defineModule, defineService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { CharacterInfo } from "@parison-api/core.npc";
import { cleanup, within } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";

import definition from "../index.ts";
import type { SceneContent } from "./document.ts";

const MIRA = "01890000-0000-7000-8000-000000000001";

/**
 * Returns what a step stores.
 *
 * @param kind - the name of a kind Parison brings
 * @param data - its fields
 * @returns the payload
 */
function core(kind: string, data: unknown) {
  return { $payload: `core.cutscene:${kind}`, version: 1, data };
}

/** A scene with a choice, a step of another module, one nobody knows and one without a place. */
const SCENE: SceneContent = {
  key: "festival",
  cast: [
    { id: "mira", who: { character: { document: MIRA } } },
    { id: "you", who: { player: true } },
  ],
  steps: [
    { id: "a", note: "Slowly", step: core("wait", { millis: 1500 }) },
    { id: "b", step: core("line", { speaker: "mira" }) },
    { id: "c", step: core("walk", { who: "you", to: { at: "cell", x: 1, y: 2 } }) },
    { id: "d", step: core("choice", { answers: [{ id: "yes" }, { id: "no" }] }) },
    { id: "e", in: { step: "d", outcome: "yes" }, step: core("line", {}) },
    { id: "f", step: { $payload: "acme.sky:fireworks", version: 2, data: { rockets: 12 } } },
    { id: "g", step: { $payload: "acme.gone:dance", version: 1 } },
    { id: "h", in: { step: "d", outcome: "removed" }, step: core("end", {}) },
  ],
};

/** The list of that character, the same object every time. */
const EVERYBODY: Loadable<readonly CharacterInfo[]> = { state: "ready", value: [{ id: MIRA, name: "Mira Baker", nameText: null, face: null, expressions: [], outfits: [] }] };

/** The characters module with one character. */
const characters = defineModule({
  id: "core.npc",
  views: [],
  services: [
    defineService("core.npc/characters@1", {
      version: "1.0",
      create: () =>
        ({
          get: (id: string): Loadable<CharacterInfo> =>
            id === MIRA ? { state: "ready", value: { id, name: "Mira Baker", nameText: null, face: null, expressions: [], outfits: [] } } : { state: "missing" },
          list: () => EVERYBODY,
          subscribe: () => () => undefined,
        }) as never,
    }),
  ],
});

/**
 * Opens a scene beside a module that adds fireworks.
 *
 * @param content - the scene
 * @returns the view
 */
async function open(content: SceneContent) {
  const view = definition.views.find((entry) => entry.id === "scene");
  if (view === undefined) throw new Error("no scene view");
  const fireworks = {
    type: "acme.sky:fireworks",
    version: 2,
    title: { en: "Fireworks" },
    sentence: { en: "{rockets} rockets rise" },
    container: false,
    schema: { fields: [] },
    length: { kind: "unknown" },
  };
  const host = createFakeHost({ role: "VIEWER", modules: [definition, characters], extensions: { "core.cutscene/steps@1": [{ contributor: "acme.sky", data: fireworks }] } });
  return renderView(view, { content, module: definition, host });
}

afterEach(() => cleanup());

test("every step is told in words, in reading order, and reading changes nothing", async () => {
  const view = await open(SCENE);
  await view.findByText("12 rockets rise");
  const rows = within(view.getByRole("list", { name: /^The steps of/ })).getAllByRole("listitem");
  expect(rows.map((row) => row.textContent)).toEqual([
    "1Nothing happens for 1,500 msSlowly",
    "2Mira Baker speaks",
    "3The player: Walk somewhere",
    "4The player answersAnswer 15The narrator speaksAnswer 2Nothing more happens here.",
    "5The narrator speaks",
    "612 rockets rise",
    "7A step of a module that is turned off or missing. It stays as it is.",
  ]);
  expect(within(view.getByRole("list", { name: "Without a place" })).getAllByRole("listitem")).toHaveLength(1);
  expect(view.content()).toEqual(SCENE);
});

test("damaged steps say so and leave the others alone", async () => {
  const view = await open({ key: "", cast: [], steps: [{ id: "a" }, { id: "b", step: core("choice", null) }, null, { id: "c", step: core("end", {}) }] as never });
  expect(await view.findByText("A step of a module that is turned off or missing. It stays as it is.")).toBeTruthy();
  expect(view.getByText("The player answers")).toBeTruthy();
  expect(view.getByText("The scene ends here")).toBeTruthy();
});

test("an empty scene says what will stand here", async () => {
  const view = await open({ key: "", cast: [], steps: [] });
  expect(await view.findByRole("heading", { name: "Nothing happens yet" })).toBeTruthy();
  expect(view.queryByRole("list")).toBeNull();
});
