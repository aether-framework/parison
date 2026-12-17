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
 * Tests of one moment: two texts and nothing else to fill in, everything else offered by name, and calm words where
 * another module is missing.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";
import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, FakeModule, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { PointJson, StoryJson } from "../api.ts";
import { SHAPES } from "../catalog.ts";
import definition from "../index.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { chooseShape, EMPTY_STORY } from "../model/story.ts";
import { NAME_POINT } from "../service/actions.ts";
import { STORY_DOCUMENT } from "../service/documents.ts";
import { addPoint, requestError } from "../testing/pointActions.ts";

const pointView = definition.views[1];

/** The Characters module, which only has to be there. */
const CHARACTERS: FakeModule = { definition: defineModule({ id: "core.npc", views: [] }), displayName: "Characters" };

/** The World module with its field for a flag. */
const WORLD: FakeModule = {
  definition: defineModule({
    id: "core.world",
    views: [],
    slots: [defineProvidedComponent("core.world/field-editor@1")],
    contributions: [provideComponent("core.world/field-editor@1", async () => function FlagField({ value, onChange }: { readonly value: unknown; readonly onChange: (value: unknown) => void }): ReactElement {
      return <button type="button" onClick={() => onChange({ world: { document: "w1" }, flag: "bridge" })}>{value === null ? "Pick a flag" : (value as { readonly flag: string }).flag}</button>;
    })],
  }),
  displayName: "World",
};

/**
 * Opens a moment.
 *
 * @param content - what differs from an empty moment
 * @param options - the host, the modules, the role and the language
 * @param story - the story of the project; `null` for none
 * @returns the rendered view
 */
async function open(content: Partial<PointJson> = { title: "A knock", rank: "M" }, options: Partial<RenderViewOptions<unknown>> = {}, story: StoryJson | null = EMPTY_STORY) {
  if (pointView === undefined) throw new Error("the module declares no view of a moment");
  const host: FakeHost = options.host ?? createFakeHost();
  if (story !== null) host.server.add({ id: "story", module: STORY_DOCUMENT.module, type: STORY_DOCUMENT.name, name: "Story", content: story });
  const view = await renderView(pointView, { content: { ...EMPTY_POINT, ...content }, module: definition, ...options, host });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  return {
    ...view,
    point: () => view.content() as PointJson,
    // Presses a button that offers something, and gets its section.
    offer: async (name: string, title: string): Promise<HTMLElement> => {
      await view.user.click(view.getByRole("button", { name }));
      return view.getByRole("region", { name: title });
    },
  };
}

describe("a moment", () => {
  afterEach(cleanup);

  test("shows its two texts and offers the rest by name", async () => {
    const view = await open();

    expect(view.getAllByRole("textbox").map((field) => field.getAttribute("aria-labelledby")).length).toBe(2);
    expect(view.queryByRole("region", { name: "Your notes" })).toBeNull();
    expect(within(view.getByRole("region", { name: "What else belongs to it?" })).getAllByRole("button").map((button) => button.textContent)).toEqual(["Who is there", "A thread it belongs to", "What it changes or needs", "A note"]);
  });

  test("shows what is filled without asking, and nothing to fill in to somebody who may only read", async () => {
    const view = await open({ title: "A knock", rank: "M", notes: [{ id: "n", text: "Rain" }] }, { role: "VIEWER" });

    expect(view.getByRole("region", { name: "Your notes" })).toBeTruthy();
    expect(view.queryByRole("region", { name: "What else belongs to it?" })).toBeNull();
    expect(view.getAllByRole("textbox").every((field) => (field as HTMLTextAreaElement).readOnly)).toBe(true);
    expect(view.queryByRole("button", { name: /Delete|Another/ })).toBeNull();
    expect(view.getAllByText(/only read/)).toHaveLength(1);
  });

  test("says its place and leads to the moments beside it and back to the list", async () => {
    const host = createFakeHost();
    addPoint(host, "before", { title: "The storm", rank: "B" });
    addPoint(host, "after", { title: "Morning", rank: "T" });
    const view = await open({ title: "A knock", rank: "M" }, { host });

    expect(view.getByText("Moment 2 of 3")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "After it: Morning" }));
    await view.user.click(view.getByRole("button", { name: "All moments" }));
    expect(host.openedDocuments).toEqual([{ documentId: "after", intent: null }, { documentId: "story", intent: { tab: "moments" } }]);
  });

  test("a note is written where it is begun, and deleting it can be undone", async () => {
    const view = await open();

    await view.offer("A note", "Your notes");
    expect(document.activeElement).toBe(view.getByRole("textbox", { name: "Note 1" }));
    await view.user.keyboard("It rains all night.");
    expect(view.point().notes.map((note) => note.text)).toEqual(["It rains all night."]);

    await view.user.click(view.getByRole("button", { name: "Delete note 1" }));
    expect(view.point().notes).toEqual([]);
    act(() => view.document.handle.history.undo());
    expect(view.point().notes.map((note) => note.text)).toEqual(["It rains all night."]);
  });

  test("characters come from the project; one nobody can see stays and is said", async () => {
    const host = createFakeHost();
    host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: {} });
    const view = await open({ title: "A knock", rank: "M", people: [{ id: "a", character: { character: { document: "gone" } } }] }, { host, modules: [CHARACTERS] });

    const people = view.getByRole("region", { name: "Who is there?" });
    expect(people.textContent).toContain("A character you cannot see, or who was deleted");
    await view.user.click(within(people).getByRole("combobox", { name: "Choose a character" }));
    await view.user.click(view.getByRole("option", { name: "Mira" }));

    expect(view.point().people.map((person) => person.character.character.document)).toEqual(["gone", "mira"]);
    await view.user.click(view.getByRole("button", { name: "Open Mira" }));
    expect(host.openedDocuments.at(-1)?.documentId).toBe("mira");
  });

  test("without the Characters and World modules it says so and keeps what is stored", async () => {
    const content = { title: "A knock", rank: "M", people: [{ id: "a", character: { character: { document: "npc" } } }], flags: [{ id: "f", flag: { world: { document: "w1" }, flag: "bridge" }, meaning: "sets" }] } as unknown as Partial<PointJson>;
    const view = await open(content);

    expect(view.getByText("The characters are switched off in this project. Who is there stays stored.")).toBeTruthy();
    expect(view.getByText("The world is switched off in this project. The flags stay stored.")).toBeTruthy();
    expect(view.queryByRole("alert")).toBeNull();
    expect(view.point().people).toHaveLength(1);
    expect(view.point().flags).toHaveLength(1);
  });

  test("a project without characters says there are none yet", async () => {
    const view = await open(undefined, { modules: [CHARACTERS] });

    expect((await view.offer("Who is there", "Who is there?")).textContent).toContain("There are no characters in this project yet.");
  });

  test("a flag is picked in the World module's own field and can change its meaning", async () => {
    const view = await open(undefined, { modules: [WORLD] });

    const flags = await view.offer("What it changes or needs", "What does it change or need?");
    await act(() => view.host.clock.advance(0));
    await view.user.click(await within(flags).findByRole("button", { name: "Pick a flag" }));
    expect(view.point().flags).toMatchObject([{ flag: { world: { document: "w1" }, flag: "bridge" }, meaning: "sets" }]);
    await view.user.click(view.getByRole("combobox", { name: "What it has to do with the moment" }));
    await view.user.click(view.getByRole("option", { name: "It only happens if this is true" }));
    expect(view.point().flags).toMatchObject([{ flag: { flag: "bridge" }, meaning: "needs" }]);
    await view.user.click(view.getByRole("button", { name: "Take the flag out" }));
    expect(view.point().flags).toEqual([]);
  });

  test("a thread can be taken, and a new one begun on the spot goes into the story", async () => {
    const view = await open(undefined, {}, { ...EMPTY_STORY, threads: [{ id: "th1", name: "The stranger", color: "sky", question: "" }] });

    const threads = await view.offer("A thread it belongs to", "What keeps coming back here?");
    await view.user.click(within(threads).getByRole("button", { name: "The stranger" }));
    expect(view.point().threads).toEqual([{ id: "th1" }]);
    await view.user.click(within(threads).getByRole("button", { name: "Begin a new thread" }));
    await view.user.keyboard("The lamp{Enter}");
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));
    await act(() => view.host.clock.advance(0));

    const stored = (view.host.server.get("story")?.content as StoryJson).threads;
    expect(stored.map((thread) => thread.name)).toEqual(["The stranger", "The lamp"]);
    expect(view.point().threads.map((thread) => thread.id)).toEqual(stored.map((thread) => thread.id));
    expect(within(threads).getByRole("button", { name: "The lamp", pressed: true })).toBeTruthy();
  });

  test("its part of the story is offered once there is a shape, and shows the question of the part", async () => {
    const [shape] = SHAPES;
    if (shape === undefined) throw new Error("there is no shape");
    let slots = 0;
    const view = await open(undefined, {}, chooseShape(EMPTY_STORY, shape, () => `slot-${String(slots++)}`));

    const part = await view.offer("Its part of the story", "Where in the story is it?");
    await view.user.click(within(part).getByRole("combobox"));
    await view.user.click(view.getByRole("option", { name: shape.slots[0]?.label.en }));

    expect(view.point().slotId).toBe("slot-0");
    expect(part.textContent).toContain(shape.slots[0]?.question.en);
  });

  test("the name of the document follows the title once the person leaves it", async () => {
    const view = await open();
    view.host.setAction(NAME_POINT.id, () => ({}));

    await view.user.type(view.getByRole("textbox", { name: "Title" }), " at the door");
    expect(view.host.actionRuns(NAME_POINT.id)).toEqual([]);
    await view.user.tab();
    for (let round = 0; round < 4; round += 1) await act(() => view.host.clock.advance(0));

    expect(view.host.actionRuns(NAME_POINT.id)).toMatchObject([{ id: view.documentId, was: "A knock" }]);
    expect((view.host.server.get(view.documentId)?.content as PointJson).title).toBe("A knock at the door");
  });

  test("the name of the document is asked for again once when the project still showed the version before the save", async () => {
    const view = await open();
    let asked = 0;
    view.host.setAction(NAME_POINT.id, () => {
      asked += 1;
      if (asked === 1) throw requestError("Somebody changed it meanwhile.", 409);
      return {};
    });

    await view.user.type(view.getByRole("textbox", { name: "Title" }), " at the door");
    await view.user.tab();
    for (let round = 0; round < 4; round += 1) await act(() => view.host.clock.advance(0));
    await act(() => view.host.clock.advance(2000));
    for (let round = 0; round < 4; round += 1) await act(() => view.host.clock.advance(0));

    expect(view.host.actionRuns(NAME_POINT.id)).toHaveLength(2);
  });
});
