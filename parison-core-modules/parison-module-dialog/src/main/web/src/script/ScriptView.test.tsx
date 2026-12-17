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
 * Tests the view of a conversation through its screen: every part is told in words, a jump leads to its target, and a
 * module that is off or a character that is gone takes nothing else with it.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, defineService, provideComponent } from "@parison/module-sdk";
import type { Loadable, ModuleUiDefinition } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { CharacterInfo } from "@parison-api/core.npc";
import { cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";
import type { DialogContent } from "./document.ts";

const MIRA = "01890000-0000-7000-8000-000000000001";
const GONE = "01890000-0000-7000-8000-000000000002";

/** A conversation with a part of every kind. */
const CONVERSATION: DialogContent = {
  key: "bakery",
  cast: [
    { id: "mira", who: { character: { document: MIRA, type: "character" } } },
    { id: "ghost", who: { character: { document: GONE, type: "character" } } },
    { id: "you", who: { player: true } },
    { id: "voice", who: { extra: "A voice from above" } },
  ],
  nodes: [
    { id: "hello", kind: "line", name: "Mira greets", line: { speaker: "mira" } },
    { id: "boo", kind: "line", line: { speaker: "ghost" } },
    { id: "rain", kind: "line", line: {} },
    { id: "above", kind: "line", line: { speaker: "voice" } },
    { id: "who", kind: "line", line: { speaker: "nobody" } },
    {
      id: "ask",
      kind: "choice",
      choice: {
        answers: [
          { id: "buy", once: true, when: { all: [{ flag: "x" }] }, effects: [{ set: 1 }, { set: 2 }] },
          { id: "leave", when: { all: [] } },
        ],
      },
    },
    { id: "check", kind: "if", when: { all: [{ flag: "x" }] }, in: { node: "ask", outcome: "buy" } },
    { id: "again", kind: "jump", target: "hello", in: { node: "check", outcome: "then" } },
    { id: "lost", kind: "jump", target: "removed", in: { node: "check", outcome: "otherwise" } },
    { id: "pay", kind: "change", effects: [{ set: 1 }], in: { node: "ask", outcome: "buy" } },
    { id: "play", kind: "call", scene: {}, waits: true, in: { node: "ask", outcome: "leave" } },
    { id: "bye", kind: "end", in: { node: "ask", outcome: "leave" } },
    { id: "shop", kind: "contributed", payload: { $payload: "acme.shop:open" } },
    { id: "dance", kind: "contributed", payload: { $payload: "acme.dance:dance" } },
    { id: "future", kind: "hologram" },
    { id: "stray", kind: "line", line: {}, in: { node: "ask", outcome: "removed" } },
  ],
};

/**
 * Answers for a character: one is there, every other is gone.
 *
 * @param id - the character's id
 * @returns the character
 */
function character(id: string): Loadable<CharacterInfo> {
  return id === MIRA ? { state: "ready", value: { id, name: "Mira Baker", nameText: null, face: null, expressions: [], outfits: [] } } : { state: "missing" };
}

/** What the characters module lists: nobody, as one stable snapshot. */
const NOBODY_LISTED = { state: "ready", value: [] } as const;

/** The characters module with one character. */
const characters = defineModule({
  id: "core.npc",
  views: [],
  services: [
    defineService("core.npc/characters@1", {
      version: "1.0",
      create: () => ({ get: character, list: () => NOBODY_LISTED, subscribe: () => () => undefined }) as never,
    }),
  ],
});

/** The world module with fields that tell what they were given. */
const world = defineModule({
  id: "core.world",
  views: [],
  slots: [defineProvidedComponent("core.world/condition-field@1"), defineProvidedComponent("core.world/effect-field@1")],
  contributions: [
    provideComponent("core.world/condition-field@1", async () => (props) => <p data-read-only={props.readOnly}>The condition field</p>),
    provideComponent("core.world/effect-field@1", async () => (props) => <p data-read-only={props.readOnly}>The field of {(props.value as readonly unknown[]).length} changes</p>),
  ],
});

/**
 * Opens a conversation.
 *
 * @param content - the conversation
 * @param modules - the other modules that are on
 * @returns the view
 */
async function open(content: DialogContent, modules: readonly ModuleUiDefinition[] = [characters, world]) {
  const view = definition.views.find((entry) => entry.id === "dialog");
  if (view === undefined) throw new Error("no dialog view");
  const host = createFakeHost({
    modules: [definition, ...modules],
    extensions: { "core.dialog/nodes@1": [{ contributor: "acme.shop", data: { type: "acme.shop:open", title: { en: "Opens the shop" }, outcomes: [{ id: "heads", title: { en: "Heads up" } }, { id: "tails" }] } }] },
  });
  return renderView(view, { content, module: definition, host, role: "VIEWER" });
}

afterEach(() => cleanup());

describe("the view of a conversation", () => {
  test("every part is told in words, in reading order", async () => {
    const view = await open(CONVERSATION);
    const flow = await view.findByRole("list", { name: /^The conversation/ });
    await view.findByText("Opens the shop");
    const rows = within(flow)
      .getAllByRole("listitem")
      .map((row) => row.textContent);

    expect(rows).toEqual([
      "Mira BakerMira greets",
      "A character that is gone or hidden from youLine 2",
      "NarratorLine 3",
      "A voice from aboveLine 4",
      "Somebody who is not in the castLine 5",
      "The player chooses",
      expect.stringMatching(/^Answer 1Can be given only onceOnly under a condition.*Changes 2 things in the game/),
      expect.stringMatching(/^Depends on a condition/),
      "If it holds",
      "Goes on at “Mira greets”",
      "Otherwise",
      "Goes on at a part that no longer exists",
      expect.stringMatching(/^Changes one thing in the game/),
      "Answer 2",
      "A scene plays, and the conversation goes on after it",
      "The conversation ends",
      "Opens the shop",
      "A part of a module that is turned off or missing",
      "A part this version cannot show. It stays as it is.",
    ]);
    expect(within(view.getByRole("list", { name: "Nobody gets here" })).getAllByRole("listitem")).toHaveLength(1);
    expect(view.content()).toEqual(CONVERSATION);
  });

  test("a jump moves the focus to its target", async () => {
    const view = await open(CONVERSATION);
    fireEvent.click(await view.findByRole("button", { name: "Goes on at “Mira greets”" }));
    expect(document.activeElement?.textContent).toBe("Mira BakerMira greets");
  });

  test("conditions and changes are shown by the World module, only to read", async () => {
    const view = await open(CONVERSATION);
    const fields = [...(await view.findAllByText("The condition field")), ...(await view.findAllByText(/^The field of \d changes$/))];
    expect(fields.map((field) => field.dataset.readOnly)).toEqual(["true", "true", "true", "true"]);
  });

  test("without the other modules the conversation is still there and says what is missing", async () => {
    const view = await open(CONVERSATION, []);
    expect(await view.findAllByText("A character; the Characters module is turned off")).toHaveLength(2);
    expect(view.getAllByText("The World module is turned off, so this cannot be shown.").length).toBe(4);
    expect(view.getByText("A voice from above")).toBeTruthy();
  });

  test("the ways of a part of another module have the names and the order that module gives them", async () => {
    const inside = (id: string, outcome: string) => ({ id, kind: "end", in: { node: "toss", outcome } });
    const view = await open({
      key: "",
      cast: [],
      nodes: [{ id: "toss", kind: "contributed", payload: { $payload: "acme.shop:open" } }, inside("a", "edge"), inside("b", "tails"), inside("c", "heads")],
    });
    await view.findByText("Opens the shop");
    const rows = view.getAllByRole("listitem").map((row) => row.textContent);
    expect(rows).toEqual(["Opens the shop", "Heads up", "The conversation ends", "Within it", "The conversation ends", "Within it", "The conversation ends"]);
  });

  test("damaged parts say so and leave the others alone", async () => {
    const view = await open({
      key: "",
      cast: [],
      nodes: [
        { id: "a", kind: "line", line: null },
        { id: "b", kind: "change", effects: "many" },
        { id: "c", kind: "contributed", payload: null },
        { id: "d", kind: "choice" },
        { id: "e", kind: "jump" },
        { id: "f", kind: "end" },
      ],
    });
    expect(await view.findAllByText("A part this version cannot show. It stays as it is.")).toHaveLength(2);
    expect(view.getAllByRole("listitem")).toHaveLength(6);
    expect(view.getByText("The conversation ends")).toBeTruthy();
  });

  test("an empty conversation says what will stand here", async () => {
    const view = await open({ key: "", cast: [], nodes: [] });
    expect(await view.findByRole("heading", { name: "Nobody says anything yet" })).toBeTruthy();
    expect(view.queryByRole("list")).toBeNull();
  });
});
