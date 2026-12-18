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
 * Tests that the name typed for a plan or a plan set is kept when the schedule it belongs to goes away meanwhile, or
 * when it is declined only after its field has left the page, after a save ran meanwhile, or because two people's names
 * wait for a decision.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { CommitInput } from "../editor/inherit/ui/CommitInput.tsx";
import definition from "../index.ts";
import { CHARACTER_DOCUMENT } from "../service/documents.ts";

/** A day with one plan in one plan set. */
const DAY = { planSets: [{ id: "always", name: "Always", when: { always: {} }, onNoPlan: "STAY_HOME", plans: [{ id: "work", name: "Work", when: { always: {} }, body: { stops: [] } }] }] };

/** Mira, built on the villager, with a day of her own. */
const MIRA = { key: "mira", inherits: { archetype: { document: "villager" } }, values: { schedule: DAY } } as unknown as CharacterJson;

/** The villager, whose day has no plan. */
const VILLAGER = { key: "villager", values: { schedule: { planSets: [] } } } as unknown as CharacterJson;

/**
 * Opens Mira's day.
 *
 * @returns the view
 */
async function open(): ReturnType<typeof renderView> {
  const host = createFakeHost();
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: { roles: [], expressions: [], relationTypes: [], relations: true, social: true } });
  host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: VILLAGER });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: MIRA });
  const view = definition.views.find((entry) => entry.id === "character");
  if (view === undefined) throw new Error("no character view");
  const rendered = await renderView(view, { content: MIRA, module: definition, host, reopen: "mira" });
  await rendered.user.click(rendered.getByRole("tab", { name: "Day" }));
  return rendered;
}

/** An open view. */
type View = Awaited<ReturnType<typeof open>>;

/**
 * Types over a name without leaving its field.
 *
 * @param view - the view
 * @param label - the field's label
 * @param text - the new name
 */
async function type(view: View, label: string, text: string): Promise<void> {
  const field = await view.findByRole("textbox", { name: label });
  await view.user.clear(field);
  await view.user.type(field, text);
}

/**
 * Lets a colleague give up Mira's own day for the villager's, and this tab hear of it.
 *
 * @param view - the view
 */
async function takeTheVillagers(view: View): Promise<void> {
  view.host.server.edit(view.documentId, (content) => ({ ...(content as CharacterJson), values: {} }));
  await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
}

/**
 * Waits until nothing is unsaved.
 *
 * @param view - the view
 */
async function saved(view: View): Promise<void> {
  await act(() => view.document.handle.flush());
  await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
}

afterEach(() => cleanup());

describe("a name typed while a colleague takes the archetype's day", () => {
  test.each([
    ["Name of the plan", "Work"],
    ["Name of the plan set", "Always"],
  ])("%s is shown until the person discards it", async (label, stored) => {
    const view = await open();
    await type(view, label, "Forge");
    await takeTheVillagers(view);
    const told = `“${stored}” is no longer in this schedule. You had typed “Forge” as its name.`;
    expect((await view.findByRole("alert")).textContent).toBe(told);
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await view.user.click(view.getByRole("tab", { name: "Day" }));
    expect((await view.findByRole("alert")).textContent).toBe(told);
    expect((view.document.handle.content as CharacterJson).values?.schedule).toBeUndefined();
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect(view.queryByRole("alert")).toBeNull();
    await saved(view);
  });

  test("says nothing when no name was typed", async () => {
    const view = await open();
    await view.findByRole("textbox", { name: "Name of the plan" });
    await takeTheVillagers(view);
    await waitFor(() => expect(view.queryByRole("textbox", { name: "Name of the plan" })).toBeNull(), { timeout: patience(5000) });
    expect(view.queryByRole("alert")).toBeNull();
    expect(view.document.handle.saveState.status).toBe("saved");
  });
});

describe("a name typed while a colleague changes the plans", () => {
  /** A plan of the colleague's. */
  const MARKET = { id: "market", name: "Market day", when: { always: {} }, body: { stops: [] } };
  const SET = DAY.planSets[0] as (typeof DAY.planSets)[number];
  const WORK = SET.plans[0] as (typeof SET.plans)[number];

  /**
   * Types over a name and lets a colleague store other plan sets before the field is left.
   *
   * @param label - the field's label
   * @param planSets - the colleague's plan sets
   * @returns the view
   */
  async function meanwhile(label: string, planSets: readonly object[]): Promise<View> {
    const view = await open();
    await type(view, label, "Forge");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as CharacterJson), values: { schedule: { planSets } } }) as unknown as CharacterJson);
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
    return view;
  }

  /**
   * Reads the stored plan sets here and on the server, once nothing is unsaved.
   *
   * @param view - the view
   * @returns the plan sets
   */
  async function stored(view: View): Promise<unknown> {
    await saved(view);
    const here = (view.document.handle.content as CharacterJson).values?.schedule;
    expect((view.host.server.get(view.documentId)?.content as CharacterJson).values?.schedule).toEqual(here);
    return (here as unknown as { readonly planSets: unknown }).planSets;
  }

  test.each([
    ["removes the plan and adds another", "Name of the plan", "Work", [{ ...SET, plans: [MARKET] }]],
    ["only removes the plan", "Name of the plan", "Work", [{ ...SET, plans: [] }]],
    ["removes the plan set and adds another", "Name of the plan set", "Always", [{ ...SET, id: "rain", name: "Rain", plans: [MARKET] }]],
    ["removes every plan set", "Name of the plan set", "Always", []],
  ])("touches nothing of theirs and stays with the question when the colleague %s", async (_, label, name, theirs) => {
    const view = await meanwhile(label, theirs);
    expect((await view.findByRole("alert")).textContent).toBe(`“${name}” is no longer in this schedule. You had typed “Forge” as its name.`);
    expect(view.document.handle.saveState.status).toBe("pending");
    expect((view.document.handle.content as CharacterJson).values?.schedule).toEqual({ planSets: theirs });
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect(view.queryByRole("alert")).toBeNull();
    expect(await stored(view)).toEqual(theirs);
  });

  test.each([
    ["behind another", [{ ...SET, plans: [MARKET, WORK] }], [{ ...SET, plans: [MARKET, { ...WORK, name: "Forge" }] }]],
    [
      "into another plan set",
      [{ ...SET, plans: [MARKET] }, { ...SET, id: "rain", plans: [WORK] }],
      [{ ...SET, plans: [MARKET] }, { ...SET, id: "rain", plans: [{ ...WORK, name: "Forge" }] }],
    ],
  ])("is stored for its plan where the colleague moved it, %s", async (_, theirs, both) => {
    const view = await meanwhile("Name of the plan", theirs);
    await view.user.tab();
    expect(await stored(view)).toEqual(both);
    expect(view.queryByRole("alert")).toBeNull();
  });
});

test.each([
  ["saves", (view: View) => view.document.handle.flush()],
  ["hides the page", async (view: View) => {
    view.host.emitActivity("hidden");
    await view.host.clock.advance(0);
  }],
])("a name typed while two names of the plan wait for a decision stays in its field, counted as unsaved, when the person %s", async (_, leave) => {
  const view = await open();
  await type(view, "Name of the plan", "Bakery");
  await view.user.tab();
  view.host.server.edit(view.documentId, (content) => JSON.parse(JSON.stringify(content).replace('"Work"', '"Forge"')) as CharacterJson);
  await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
  await act(() => view.document.handle.flush());
  await waitFor(() => expect(view.document.handle.conflicts).toHaveLength(1), { timeout: patience(5000) });
  const name = (await view.findByRole("textbox", { name: "Name of the plan" })) as HTMLInputElement;
  const decided = name.value;
  await type(view, "Name of the plan", "Mill");
  for (let save = 0; save < 2; save += 1) {
    await act(async () => void (await leave(view)));
    expect(name.value).toBe("Mill");
    expect(view.document.handle.saveState.status).not.toBe("saved");
    expect(JSON.stringify(view.document.handle.content)).toContain(`"${decided}"`);
  }
});

test("a name is stored, and a plan removed here takes a name not stored with it", async () => {
  const view = await open();
  await type(view, "Name of the plan", "Forge");
  await view.user.click(view.getByRole("tab", { name: "Profile" }));
  await saved(view);
  expect(JSON.stringify((view.document.handle.content as CharacterJson).values?.schedule)).toContain('"Forge"');
  await view.user.click(view.getByRole("tab", { name: "Day" }));
  await type(view, "Name of the plan", "Smithy");
  // A colleague's name meanwhile leaves the typed one unstored until the person answers.
  view.host.server.edit(view.documentId, (content) => JSON.parse(JSON.stringify(content).replace("Forge", "Bakery")) as CharacterJson);
  await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
  expect((await view.findByRole("alert")).textContent).toContain("Bakery");
  await view.user.click(view.getByRole("button", { name: "Remove plan “Bakery”" }));
  await waitFor(() => expect(view.queryByRole("textbox", { name: "Name of the plan" })).toBeNull(), { timeout: patience(5000) });
  expect(view.queryByRole("alert")).toBeNull();
  await saved(view);
});

test.each([
  [false, "Forge", "pending"],
  [true, "Work", "saved"],
])("a name answered with %s only after its field has left the page waits as %s", async (answer, shown, status) => {
  let settle: (taken: boolean) => void = () => undefined;
  /**
   * A section with one name, which a button hides and shows.
   *
   * @returns the section
   */
  function Section(): ReactElement {
    const [open, setOpen] = useState(true);
    return (
      <>
        <button type="button" onClick={() => setOpen((now) => !now)}>
          Section
        </button>
        {open ? <CommitInput label="Name" value="Work" draftKey="name" onCommit={() => new Promise<boolean>((resolve) => (settle = resolve))} /> : null}
      </>
    );
  }
  const view = await renderView(Section, { documentType: CHARACTER_DOCUMENT, content: MIRA, module: definition, host: createFakeHost() });
  await type(view, "Name", "Forge{Enter}");
  await view.user.click(view.getByRole("button", { name: "Section" }));
  expect(view.document.handle.saveState.status).toBe("pending");
  await act(async () => settle(answer));
  expect(view.document.handle.saveState.status).toBe(status);
  await view.user.click(view.getByRole("button", { name: "Section" }));
  expect((view.getByRole("textbox", { name: "Name" }) as HTMLInputElement).value).toBe(shown);
});

test.each([
  [false, "Forge", "pending"],
  [true, "Work", "saved"],
])("a name answered with %s after a save ran meanwhile is shown as %s and waits as %s", async (answer, shown, status) => {
  let settle: (taken: boolean) => void = () => undefined;
  /**
   * One name, whose store is answered later.
   *
   * @returns the field
   */
  function Name(): ReactElement {
    return <CommitInput label="Name" value="Work" draftKey="name" onCommit={() => new Promise<boolean>((resolve) => (settle = resolve))} />;
  }
  const view = await renderView(Name, { documentType: CHARACTER_DOCUMENT, content: MIRA, module: definition, host: createFakeHost() });
  await type(view, "Name", "Forge{Enter}");
  await act(() => view.document.handle.flush());
  expect(view.document.handle.saveState.status).toBe("pending");
  await act(async () => settle(answer));
  expect((view.getByRole("textbox", { name: "Name" }) as HTMLInputElement).value).toBe(shown);
  expect(view.document.handle.saveState.status).toBe(status);
});

test("a name whose store fails is back in its field, and discarding it leaves nothing unsaved", async () => {
  let fail: (reason: Error) => void = () => undefined;
  /**
   * One name, whose store fails later.
   *
   * @returns the field
   */
  function Name(): ReactElement {
    return <CommitInput label="Name" value="Work" draftKey="name" onCommit={() => new Promise<boolean>((_, reject) => (fail = reject))} />;
  }
  const view = await renderView(Name, { documentType: CHARACTER_DOCUMENT, content: MIRA, module: definition, host: createFakeHost() });
  await type(view, "Name", "Forge{Enter}");
  await act(async () => fail(new Error("no answer")));
  const name = view.getByRole("textbox", { name: "Name" }) as HTMLInputElement;
  expect(name.value).toBe("Forge");
  expect(view.document.handle.saveState.status).toBe("pending");
  await view.user.type(name, "{Escape}");
  expect(name.value).toBe("Work");
  expect(view.document.handle.saveState.status).toBe("saved");
});
