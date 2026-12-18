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
 * Tests that text waiting in a module's section goes with its aspect: kept while the aspect is only out of sight, let
 * go once the person removes or resets it, so the document reads as saved again and a new aspect starts without it,
 * and asked about when someone else did.
 *
 * @packageDocumentation
 */

import { contribute, defineMessages, defineModule, useDraft, useLeftDraft } from "@parison/module-sdk";
import { createFakeHost, DOCUMENT_TIMING, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, expect, test } from "vitest";

import definition from "../../index.ts";

import type { AspectSectionProps } from "./sectionTypes.ts";

/** The aspect's payload type. */
const GIVER = "acme.quests:giver";

/**
 * A section whose field never takes what is typed, as a field with a refused number.
 *
 * @param props - the section's properties
 * @returns the field
 */
function GiverSection(props: AspectSectionProps): ReactElement {
  const place = `aspect:${GIVER}`;
  const left = useLeftDraft(place);
  const [typed, setTyped] = useState(left ?? "");
  useDraft(place, typed === "" ? null : { flush: () => false, text: typed });
  return <input aria-label="Reward" readOnly={!props.canEdit} value={typed} onChange={(event) => setTyped(event.target.value)} />;
}

/** The module that adds the aspect. */
const QUESTS = defineModule({
  id: "acme.quests",
  messages: defineMessages({ en: { title: "Quests" } }),
  views: [],
  contributions: [contribute("core.npc/sections@1", "giver", { payload: GIVER, load: () => Promise.resolve(GiverSection) })],
});

/** Mira with the aspect. */
const MIRA = { key: "mira", values: {}, aspects: [{ $payload: GIVER, version: 1, data: { reward: 5 } }] };

/** An archetype with the aspect. */
const VILLAGER = { key: "villager", values: {}, aspects: [{ $payload: GIVER, version: 1, data: { reward: 2 } }] };

/** Mira with the aspect, made from the archetype. */
const MIRA_OF_VILLAGER = { ...MIRA, inherits: { archetype: { document: "villager" } } };

/**
 * Opens Mira with the aspect on her, goes to its section and types.
 *
 * @param content - Mira
 * @returns the view
 */
async function open(content: unknown = MIRA) {
  const host = createFakeHost({ modules: [definition, QUESTS], confirm: () => true });
  host.setExtensions("core.npc/aspects@1", [{ contributor: "acme.quests", data: { type: GIVER, title: { en: "Quest giver" }, inheritable: true, start: { reward: 1 } } }]);
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: { roles: [], expressions: [], relationTypes: [], relations: true, social: true } });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content });
  host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: VILLAGER });
  const character = definition.views.find((entry) => entry.id === "character");
  if (character === undefined) throw new Error("no character view");
  const view = await renderView(character, { content, module: definition, host, reopen: "mira" });
  await view.user.click(view.getByRole("tab", { name: "Modules" }));
  await view.user.type(await view.findByRole("textbox", { name: "Reward" }), "abc");
  return view;
}

/**
 * Stores Mira as a colleague elsewhere does.
 *
 * @param view - the open character
 * @param content - what the colleague stores
 * @returns a promise that settles once this tab has heard of it
 */
async function elsewhere(view: Awaited<ReturnType<typeof open>>, content: unknown): Promise<void> {
  view.host.server.edit(view.documentId, () => content);
  await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
}

afterEach(cleanup);

test("what waits in a module's section is there after another section", async () => {
  const view = await open();
  await view.user.click(view.getByRole("tab", { name: "Profile" }));
  expect(view.document.handle.saveState.status).toBe("pending");
  await view.user.click(view.getByRole("tab", { name: "Modules" }));
  expect(((await view.findByRole("textbox", { name: "Reward" })) as HTMLInputElement).value).toBe("abc");
});

test("what waits in a module's section goes with its aspect and does not come back with a new one", async () => {
  const view = await open();
  await view.user.click(view.getByRole("button", { name: "Remove" }));
  await waitFor(() => expect(view.queryByRole("textbox", { name: "Reward" })).toBeNull());
  await act(() => view.document.handle.flush());
  await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  act(() => void view.document.handle.change(() => MIRA));
  expect(((await view.findByRole("textbox", { name: "Reward" })) as HTMLInputElement).value).toBe("");
});

test("what waits in a module's section goes with the person's own reset", async () => {
  const view = await open(MIRA_OF_VILLAGER);
  await view.user.click(view.getByRole("button", { name: "Use Villager's again" }));
  await waitFor(() => expect((view.getByRole("textbox", { name: "Reward" }) as HTMLInputElement).value).toBe(""));
  await act(() => view.document.handle.flush());
  await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  await view.user.click(view.getByRole("button", { name: "Customize" }));
  await waitFor(() => expect((view.getByRole("textbox", { name: "Reward" }) as HTMLInputElement).readOnly).toBe(false));
  expect((view.getByRole("textbox", { name: "Reward" }) as HTMLInputElement).value).toBe("");
});

test("what waits in a module's section stays there when someone else takes the archetype's values", async () => {
  const view = await open(MIRA_OF_VILLAGER);
  await elsewhere(view, { ...MIRA_OF_VILLAGER, aspects: [] });
  await waitFor(() => expect((view.getByRole("textbox", { name: "Reward" }) as HTMLInputElement).readOnly).toBe(true));
  await view.user.click(view.getByRole("tab", { name: "Profile" }));
  await view.user.click(view.getByRole("tab", { name: "Modules" }));
  expect(((await view.findByRole("textbox", { name: "Reward" })) as HTMLInputElement).value).toBe("abc");
  expect(view.document.handle.saveState.status).toBe("pending");
});

for (const away of [false, true]) {
  const when = away ? ", also while the person was in another section" : "";
  test(`what waits in a module's section is asked about when someone else removes the aspect${when}`, async () => {
    const view = await open();
    if (away) await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await elsewhere(view, { ...MIRA, aspects: [] });
    if (away) await view.user.click(view.getByRole("tab", { name: "Modules" }));
    expect((await view.findByRole("alert")).textContent).toBe("This was emptied in the meantime.");
    expect(view.queryByRole("textbox", { name: "Reward" })).toBeNull();
    expect(view.document.handle.saveState.status).toBe("pending");
    expect(view.getByRole("heading", { name: "Quest giver" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect(view.queryByRole("alert")).toBeNull();
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });
}

test("what waits for a removed aspect is back in its field once the aspect is", async () => {
  const view = await open();
  await elsewhere(view, { ...MIRA, aspects: [] });
  await view.findByRole("alert");
  await elsewhere(view, MIRA);
  expect(((await view.findByRole("textbox", { name: "Reward" })) as HTMLInputElement).value).toBe("abc");
  expect(view.queryByRole("alert")).toBeNull();
});

for (const away of [false, true]) {
  const when = away ? ", also while the person was in another section" : "";
  test(`a removed aspect comes back as it was, with what waits in its field, when the person keeps it${when}`, async () => {
    const view = await open();
    if (away) await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await elsewhere(view, { ...MIRA, aspects: [] });
    if (away) await view.user.click(view.getByRole("tab", { name: "Modules" }));
    await view.user.click(await view.findByRole("button", { name: "Keep it with my text" }));
    expect(((await view.findByRole("textbox", { name: "Reward" })) as HTMLInputElement).value).toBe("abc");
    expect(view.queryByRole("alert")).toBeNull();
    expect(view.document.handle.content).toEqual(MIRA);
  });
}
