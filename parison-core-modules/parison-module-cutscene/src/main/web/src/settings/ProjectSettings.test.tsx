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
 * Tests the settings every scene of a project shares as a person meets them in the panel about the scene: nothing
 * chosen, an engine that says its size, a character deleted, and a colleague who changes the settings at the same
 * time, where no change may be lost without the person deciding.
 *
 * @packageDocumentation
 */

import { defineModule, defineService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { FakeExtensionAnswer } from "@parison/module-sdk/testing";
import type { CharacterInfo } from "@parison-api/core.npc";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, test } from "vitest";

import definition from "../index.ts";
import type { SceneContent } from "../scene/document.ts";

/** The characters of the project by document. */
let characters = new Map<string, string>();

/** What the service answered last per character, as the real one keeps one object until it changes. */
let read = new Map<string, Loadable<CharacterInfo>>();

/**
 * Returns where a character stands.
 *
 * @param id - its document
 * @returns the same object every time
 */
function characterAt(id: string): Loadable<CharacterInfo> {
  const name = characters.get(id);
  const now = read.get(id) ?? (name === undefined ? { state: "missing" } : ({ state: "ready", value: { id, name, nameText: null, face: null, expressions: [], outfits: [] } } as unknown as Loadable<CharacterInfo>));
  read.set(id, now);
  return now;
}

/** The list of the characters, kept the same way. */
let listed: Loadable<readonly CharacterInfo[]> | null = null;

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
          list: () => (listed ??= { state: "ready", value: [...characters.keys()].map((id) => (characterAt(id) as { readonly value: CharacterInfo }).value) }),
          subscribe: () => () => undefined,
        }) as never,
    }),
  ],
});

/** A scene with one step, so that the panel about it can be opened. */
const SCENE = { key: "k", cast: [], steps: [{ id: "a", step: { $payload: "core.cutscene:wait", version: 1, data: { millis: 500 } } }] } as unknown as SceneContent;

/** An engine that shows 320 × 180. */
const ACME: FakeExtensionAnswer = [{ contributor: "acme.engine", data: { format: "acme", title: { en: "Acme" }, picture: { width: 320, height: 180 } } }];

/**
 * Opens a scene and its panel, in a project whose settings hold what is given.
 *
 * @param settings - the stored settings, or `null` for a project without the document
 * @param formats - what the engines say
 * @returns the view and shorthands for it
 */
async function open(settings: object | null, formats: FakeExtensionAnswer = []) {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition, npc], confirm: true, extensions: { "core.cutscene/steps@1": [], "core.cutscene/formats@1": formats } });
  if (settings !== null) host.server.add({ id: "settings", module: "core.cutscene", type: "settings", name: "Settings", content: settings });
  const view = await renderView(entry, { content: SCENE, module: definition, host });
  await view.user.click(await view.findByRole("button", { name: "About this scene" }));
  return {
    view,
    host,
    stored: () => host.server.get("settings")?.content as Readonly<Record<string, unknown>>,
    /** Lets the store save and read what the server holds. */
    settle: async (): Promise<void> => {
      await act(async () => {
        await host.clock.advance(DOCUMENT_TIMING.maxDelayMs + DOCUMENT_TIMING.refreshMs);
      });
    },
  };
}

/**
 * Types a size into the two fields and leaves them by Enter.
 *
 * @param view - the view
 * @param width - the width
 * @param height - the height
 */
async function typeSize(view: Awaited<ReturnType<typeof open>>["view"], width: string, height: string): Promise<void> {
  await view.user.clear(await view.findByRole("spinbutton", { name: "Width in pixels" }));
  await view.user.keyboard(width);
  await view.user.clear(view.getByRole("spinbutton", { name: "Height in pixels" }));
  await view.user.keyboard(`${height}{Enter}`);
}

beforeEach(() => {
  localStorage.clear();
  characters = new Map([["doc-mira", "Mira"], ["doc-jon", "Jon"]]);
  read = new Map();
  listed = null;
});
afterEach(() => cleanup());

test("with nothing chosen the panel says so, and scenes go on with 16:9 and a gray figure", async () => {
  const { view } = await open({});
  expect(await view.findByText(/Nobody chosen yet/u)).toBeTruthy();
  expect(view.getByText(/Not known how much your game shows/u)).toBeTruthy();
  await waitFor(() => expect((view.getByRole("spinbutton", { name: "Width in pixels" }) as HTMLInputElement).value).toBe("480"));
  expect((view.getByRole("spinbutton", { name: "Height in pixels" }) as HTMLInputElement).value).toBe("270");
});

test("a project without the settings document says so and still works", async () => {
  const { view } = await open(null);
  expect(await view.findByText(/This project has no scene settings/u)).toBeTruthy();
});

test("an engine's size is offered, the person's typed size wins, and forgetting it goes back to the engine", async () => {
  const { view, stored, settle } = await open({ reading: 12 }, ACME);
  expect(await view.findByText("Acme shows this much.")).toBeTruthy();
  await typeSize(view, "640", "360");
  await settle();
  await waitFor(() => expect(stored()).toEqual({ reading: 12, picture: { width: 640, height: 360 } }));
  expect(view.getByText("Chosen for this project.")).toBeTruthy();
  await view.user.click(view.getByRole("button", { name: "Forget this size" }));
  await settle();
  await waitFor(() => expect(stored()).toEqual({ reading: 12 }));
  expect(await view.findByText("Acme shows this much.")).toBeTruthy();
});

test("a size that is no size is told and never stored, and Escape brings the stored one back", async () => {
  const { view, stored, settle } = await open({ picture: { width: 400, height: 300 } });
  await typeSize(view, "0", "300");
  expect(await view.findByText(/Type whole pixels from 1 to/u)).toBeTruthy();
  await view.user.keyboard("{Escape}");
  await settle();
  expect(stored()).toEqual({ picture: { width: 400, height: 300 } });
  expect((view.getByRole("spinbutton", { name: "Width in pixels" }) as HTMLInputElement).value).toBe("400");
  expect(view.getByRole("region", { name: "About this scene" })).toBeTruthy();
});

test("the player's stand-in is picked by the keyboard, and a deleted character is told", async () => {
  const { view, stored, settle } = await open({});
  const pick = await view.findByRole("combobox", { name: "Who stands in for the player" });
  await waitFor(() => expect(pick.hasAttribute("disabled")).toBe(false));
  act(() => pick.focus());
  await view.user.keyboard("Mira{Enter}");
  await settle();
  await waitFor(() => expect(stored()).toEqual({ player: { document: "doc-mira" } }));
  cleanup();
  characters.delete("doc-mira");
  read = new Map();
  listed = null;
  const again = await open({ player: { document: "doc-mira" } });
  expect(await again.view.findByText(/This character is not in the project anymore/u)).toBeTruthy();
});

test("a colleague's player and the person's size, changed at the same time, are both kept", async () => {
  const { view, host, stored, settle } = await open({});
  await typeSize(view, "256", "224");
  host.server.edit("settings", (now) => ({ ...(now as object), player: { document: "doc-jon" } }));
  await settle();
  await settle();
  await waitFor(() => expect(stored()).toEqual({ player: { document: "doc-jon" }, picture: { width: 256, height: 224 } }));
});

test("two sizes typed at the same time are never decided silently: the person keeps theirs or takes the other", async () => {
  for (const decision of ["Keep mine", "Take theirs"] as const) {
    cleanup();
    const { view, host, stored, settle } = await open({});
    await typeSize(view, "256", "224");
    host.server.edit("settings", (now) => ({ ...(now as object), picture: { width: 320, height: 240 } }));
    await settle();
    expect(await view.findByText(/changed this at the same time: 320 × 240/u)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: decision }));
    await settle();
    await waitFor(() => expect(stored()).toEqual({ picture: decision === "Keep mine" ? { width: 256, height: 224 } : { width: 320, height: 240 } }));
  }
});
