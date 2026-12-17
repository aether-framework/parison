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
 * Tests of the page of one character: the questions, the role, whose page it is, and that nothing typed is lost when
 * a colleague writes too, the role is lowered, a second tab is open or the page closes in the middle of a word.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { ArcJson } from "../api.ts";
import definition from "../index.ts";
import { EMPTY_ARC } from "../model/arcs.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { addArc, addCharacters, CHARACTERS } from "../testing/arcActions.ts";

const arcView = definition.views.find((view) => view.id === "arc");

/** The arc of Juno, with nothing written. */
const JUNO: ArcJson = { ...EMPTY_ARC, role: "lead", character: { character: { document: "juno" } } };

/**
 * Makes a host with a story and two characters.
 *
 * @returns the host
 */
function project(): FakeHost {
  const host = createFakeHost();
  addCharacters(host, { juno: "Juno", keeper: "The Keeper" });
  host.server.add({ id: "story", module: "core.story", type: "story", name: "Story", content: EMPTY_STORY });
  return host;
}

/**
 * Opens the page of a character.
 *
 * @param content - what is written
 * @param options - the host, the modules, the role and the document to open again
 * @returns the rendered view
 */
async function open(content: ArcJson = JUNO, options: Partial<RenderViewOptions<unknown>> & { readonly host?: FakeHost } = {}) {
  if (arcView === undefined) throw new Error("the module declares no view of an arc");
  const host = options.host ?? project();
  const opened = vi.spyOn(host, "openDocument");
  const view = await renderView(arcView, { content, module: definition, modules: [CHARACTERS], ...options, host });
  for (let round = 0; round < 5; round += 1) await act(() => host.clock.advance(0));
  return {
    ...view, host, opened,
    arc: () => view.content() as ArcJson,
    stored: () => host.server.get(view.documentId)?.content as ArcJson,
    /**
     * Finds the answer of a question on this page.
     *
     * @param question - the question, or how it begins
     * @returns the field
     */
    field: (question: RegExp) => within(view.container).getByRole("textbox", { name: question }) as HTMLTextAreaElement,
  };
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("the page of a character", () => {
  test("shows whose it is without a field for the name, six questions that may stay open, and the way back", async () => {
    const view = await open();

    expect(view.getByRole("heading", { level: 1 }).textContent).toBe("Juno");
    expect(view.getAllByRole("textbox")).toHaveLength(6);
    expect((view.getByRole("radio", { name: "The story is about them" }) as HTMLInputElement).checked).toBe(true);
    await view.user.click(view.getByRole("button", { name: "Everybody in the story" }));
    expect(view.opened).toHaveBeenLastCalledWith("story", { tab: "cast" });
    expect(view.arc()).toEqual(JUNO);
  });

  test("an answer and a role are saved, and everything else stays", async () => {
    const view = await open({ ...JUNO, newer: "kept" } as unknown as ArcJson);
    await view.user.type(view.field(/want/i), "To go home");
    await view.user.click(view.getByRole("radio", { name: "Helps" }));
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs));

    expect(view.stored()).toEqual({ ...JUNO, newer: "kept", role: "ally", want: "To go home" });
  });

  test("a page that belongs to nobody asks whose it is and offers only characters without one", async () => {
    const host = project();
    addArc(host, "a1", "juno");
    const view = await open({ ...EMPTY_ARC, role: "lead" }, { host });
    const box = view.getByRole("combobox", { name: "Whose page is this?" });
    await view.user.click(box);
    expect(view.getAllByRole("option").map((option) => option.textContent)).toEqual(["The Keeper"]);
    await view.user.keyboard("{ArrowDown}{Enter}");

    expect(view.arc().character).toEqual({ character: { document: "keeper" } });
    expect(view.getByRole("heading", { level: 1 }).textContent).toBe("The Keeper");
  });

  test("a role of a newer version is named and kept", async () => {
    const view = await open({ ...JUNO, role: "narrator" } as unknown as ArcJson);
    await view.user.type(view.field(/want/i), "Peace");

    expect(view.getByText("A role from a newer version")).toBeTruthy();
    expect(view.arc().role).toBe("narrator");
  });
});

describe("nothing typed is lost", () => {
  test("two roles and two answers are choices, and nothing is written over", async () => {
    const view = await open();
    await view.user.type(view.field(/want/i), "Mine");
    await view.user.click(view.getByRole("radio", { name: "Helps" }));
    view.host.server.edit(view.documentId, (content) => ({ ...(content as ArcJson), want: "Theirs", role: "opposition" }), { username: "ada", displayName: "Ada" });
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.quietMs));

    expect(view.field(/want/i).value).toBe("Mine");
    expect(view.getByText("Theirs")).toBeTruthy();
    expect(view.getByText("Stands in the way", { selector: "blockquote" })).toBeTruthy();
    expect(view.stored()).toMatchObject({ want: "Theirs", role: "opposition" });
    for (const keep of view.getAllByRole("button", { name: "Keep mine" })) await view.user.click(keep);
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs));
    expect(view.stored()).toMatchObject({ want: "Mine", role: "ally" });
  });

  test("when the role is lowered in the middle of a sentence, the sentence stays and the page says it can only be read", async () => {
    const view = await open();
    await view.user.type(view.field(/want/i), "To go ho");
    await act(async () => {
      view.host.setRole("VIEWER");
      await view.host.clock.advance(0);
    });

    expect(view.field(/want/i).value).toBe("To go ho");
    expect(view.field(/want/i).readOnly).toBe(true);
    expect((view.getByRole("radio", { name: "Helps" }) as HTMLInputElement).disabled).toBe(true);
    expect(view.getByText("You can only read this story right now.")).toBeTruthy();
    expect(view.getAllByText(/only read/)).toHaveLength(1);
  });

  test("a second tab only reads, and what the first one types is not touched by it", async () => {
    const first = await open();
    const host = createFakeHost({ peer: first.host });
    const second = await open(JUNO, { host, reopen: first.documentId });
    await act(() => first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs));
    await first.user.type(first.field(/want/i), "To go home");
    await second.user.type(second.field(/want/i), "x");
    await act(() => first.host.clock.advance(DOCUMENT_TIMING.maxDelayMs));

    expect(second.field(/want/i).readOnly).toBe(true);
    expect(first.stored().want).toBe("To go home");
  });

  test("a word that never reached the server before the page closed is shown to nobody else", async () => {
    const view = await open();
    view.host.server.failNext("save", { problem: "network" });
    await view.user.type(view.field(/want/i), "To go ho");
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.backupMs));
    view.unmount();
    const ada = createFakeHost({ peer: view.host, user: { username: "ada", displayName: "Ada" } });
    const theirs = await open(JUNO, { host: ada, reopen: view.documentId });
    expect(theirs.field(/want/i).value).toBe("");
    expect(theirs.container.textContent).not.toContain("To go ho");
  });
});
