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
 * Tests that nothing a person types in a variant of a look, or in a stop of a day, is lost when a colleague deletes it
 * or what it is in: it stays with the question whether to keep it.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";

/** The colleague. */
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;
const ALWAYS = { all: [] };
const LOOK = { sheet: { rig: { rig: { document: "rig" } }, sheet: { asset: "sheet" } } };
const WINTER = { id: "winter", name: "Winter", when: ALWAYS, precedence: 3, weight: 2, look: LOOK };
const PLACE = { map: { document: "town" }, object: "forge" };
const STOP = { id: "forge", at: PLACE, time: { leaveAt: 480 } };
const plan = (id: string, name: string, stops: readonly object[]): object => ({ id, name, when: ALWAYS, body: { stops } });
const set = (id: string, plans: readonly object[]): object => ({ id, name: id, when: ALWAYS, onNoPlan: "STAY_HOME", plans });
const FREE = plan("free", "Free day", []);
const day = (planSets: readonly object[]): object => ({ planSets });
const DAY = day([set("always", [plan("work", "Work", [STOP, { ...STOP, id: "home", time: { leaveAt: 600 } }]), FREE]), set("rain", [])]);

/** The stored values of the character. */
type Values = { readonly appearance: { readonly look: object; readonly variants: readonly Record<string, unknown>[] }; readonly schedule: object };
const VALUES: Values = { appearance: { look: LOOK, variants: [WINTER] }, schedule: DAY };

/**
 * Opens Mira at a section.
 *
 * @param section - the section's tab
 * @returns the view, what a colleague stores, and the stored values
 */
async function open(section: string) {
  const host = createFakeHost();
  const content = { key: "mira", values: VALUES } as unknown as CharacterJson;
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content });
  const definitionOf = definition.views.find((entry) => entry.id === "character");
  if (definitionOf === undefined) throw new Error("no character view");
  const view = await renderView(definitionOf, { content, module: definition, host, reopen: "mira" });
  await view.user.click(view.getByRole("tab", { name: section }));
  return {
    view,
    jona: async (values: Partial<Values>): Promise<void> => {
      host.server.edit("mira", (now) => ({ ...(now as CharacterJson), values: { ...VALUES, ...values } }) as unknown as CharacterJson, JONA);
      await act(() => host.clock.advance(DOCUMENT_TIMING.refreshMs));
    },
    stored: (): Values => (host.server.get("mira")?.content as unknown as { readonly values: Values }).values,
  };
}

/** An open character. */
type Mira = Awaited<ReturnType<typeof open>>;

/**
 * Brings the entry back, and saves.
 *
 * @param mira - the open character
 */
async function keep(mira: Mira): Promise<void> {
  await mira.view.user.click(mira.view.getByRole("button", { name: "Keep it with my text" }));
  await act(() => mira.view.document.handle.flush());
  await waitFor(() => expect(mira.view.document.handle.saveState.status).toBe("saved"));
  expect(mira.view.queryByText(/deleted this/)).toBeNull();
}

/** The look without its variant. */
const NO_VARIANT = { appearance: { ...VALUES.appearance, variants: [] } };

afterEach(() => cleanup());

describe("a variant of a look that a colleague deletes", () => {
  test.each([
    ["Name", "Deep winter", { name: "Deep winter" }],
    ["Rank", "12", { precedence: 12 }],
    ["Share", "15", { weight: 15 }],
  ])("%s: the typing stays with the question and comes back with the variant", async (label, typed, kept) => {
    const mira = await open("Look");
    const { view, jona, stored } = mira;
    await view.user.click(await view.findByRole("tab", { name: "Winter" }));
    const field = (await view.findByRole("textbox", { name: label })) as HTMLInputElement;
    await view.user.clear(field);
    await view.user.type(field, typed.slice(0, 1));
    await jona(NO_VARIANT);
    expect(await view.findByText(/Jona deleted this/)).toBeTruthy();
    expect(document.activeElement).toBe(field);
    await view.user.type(field, typed.slice(1));
    expect(field.value).toBe(typed);
    await keep(mira);
    expect(stored().appearance.variants).toEqual([{ ...WINTER, ...kept }]);
  });

  test("goes when the person leaves it deleted, and the keyboard is at the look", async () => {
    const mira = await open("Look");
    const { view, jona, stored } = mira;
    await view.user.click(await view.findByRole("tab", { name: "Winter" }));
    await view.user.type(await view.findByRole("textbox", { name: "Name" }), " coat");
    await jona(NO_VARIANT);
    await view.user.click(await view.findByRole("button", { name: "Leave it deleted" }));
    expect(view.queryByRole("tab", { name: /Winter/ })).toBeNull();
    expect(document.activeElement?.tagName).toBe("H2");
    await act(() => view.document.handle.flush());
    expect(stored().appearance.variants).toEqual([]);
  });

  test("goes as usual when nobody types in it", async () => {
    const { view, jona } = await open("Look");
    await view.user.click(await view.findByRole("tab", { name: "Winter" }));
    await jona(NO_VARIANT);
    await waitFor(() => expect(view.queryByRole("tab", { name: "Winter" })).toBeNull());
    expect(view.queryByText(/deleted this/)).toBeNull();
  });
});

describe("a stop that a colleague deletes", () => {
  const LEFT = [STOP, { ...STOP, id: "home", time: { leaveAt: 600 } }];
  test.each([
    ["the stop", day([set("always", [plan("work", "Work", LEFT.slice(1)), FREE]), set("rain", [])])],
    ["its plan", day([set("always", [FREE]), set("rain", [])])],
    ["its plan set", day([set("rain", [])])],
  ])("%s: a time typed stays with the question and comes back", async (_, schedule) => {
    const mira = await open("Day");
    const { view, jona, stored } = mira;
    const field = (await view.findByDisplayValue("08:00")) as HTMLInputElement;
    await view.user.clear(field);
    await view.user.type(field, "07");
    await jona({ schedule });
    expect(await view.findByText(/Jona deleted this/)).toBeTruthy();
    expect(document.activeElement).toBe(field);
    await view.user.type(field, ":15");
    await view.user.tab();
    await keep(mira);
    expect(JSON.stringify(stored().schedule)).toBe(JSON.stringify(DAY).replace('"leaveAt":480', '"leaveAt":435'));
  });

  test.each([
    ["plan", day([set("always", [FREE]), set("rain", [])])],
    ["plan set", day([set("rain", [])])],
  ])("a new stop started in a %s that goes stays, with its form", async (_, schedule) => {
    const mira = await open("Day");
    const { view, jona, stored } = mira;
    await view.user.click((await view.findAllByRole("button", { name: "Add a stop" }))[0] as HTMLElement);
    const form = await view.findByRole("form", { name: "New stop" });
    const field = form.querySelector("input") as HTMLInputElement;
    await view.user.clear(field);
    await view.user.type(field, "16:3");
    await jona({ schedule });
    expect(await view.findByText(/Jona deleted this/)).toBeTruthy();
    await view.user.type(field, "0");
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    expect(view.queryByText(/deleted this/)).toBeNull();
    expect((view.getByRole("form", { name: "New stop" }).querySelector("input") as HTMLInputElement).value).toBe("16:30");
    await act(() => view.document.handle.flush());
    expect(stored().schedule).toEqual(DAY);
  });

  test("a plan that follows another plan now keeps the time typed, and takes it once it has its own stops again", async () => {
    const mira = await open("Day");
    const { view, jona, stored } = mira;
    const field = (await view.findByDisplayValue("08:00")) as HTMLInputElement;
    await view.user.clear(field);
    await view.user.type(field, "07:15");
    const work = { ...plan("work", "Work", []), body: { reuse: { character: { document: "mira" }, plan: "free" } } };
    await jona({ schedule: day([set("always", [work, FREE]), set("rain", [])]) });
    expect(view.getByDisplayValue("07:15")).toBe(field);
    expect(view.getByText(/does the same as another plan now/)).toBeTruthy();
    expect((view.getByRole("button", { name: "Keep it with my text" }) as HTMLButtonElement).getAttribute("aria-disabled") ?? "true").toBe("true");
    await jona({ schedule: day([set("always", [plan("work", "Work", []), FREE]), set("rain", [])]) });
    await keep(mira);
    expect(JSON.stringify(stored().schedule)).toContain('"leaveAt":435');
  });

  test("still waits with its time after another section", async () => {
    const mira = await open("Day");
    const { view, jona, stored } = mira;
    const field = (await view.findByDisplayValue("08:00")) as HTMLInputElement;
    await view.user.clear(field);
    await view.user.type(field, "07");
    await jona({ schedule: day([set("always", [FREE]), set("rain", [])]) });
    await view.user.type(field, ":15");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await view.user.click(view.getByRole("tab", { name: "Day" }));
    expect(await view.findByDisplayValue("07:15")).toBeTruthy();
    await keep(mira);
    expect(JSON.stringify(stored().schedule)).toContain('"leaveAt":435');
  });
});
