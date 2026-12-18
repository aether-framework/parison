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
 * Tests the birthday as a person uses it with the world's calendar: the season comes from the calendar, a day past
 * its end is refused and not stored, a stored season the calendar no longer has stays visible and stored, and without
 * a calendar the season is typed.
 *
 * @packageDocumentation
 */

import type { CalendarJson, WorldCalendar } from "@parison-api/core.world";
import { createFakeHost, DOCUMENT_TIMING, fakeService, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";

/** A world calendar with two seasons of different length. */
const CALENDAR: CalendarJson = {
  day: { start: 360, end: 1320 },
  weekdays: [{ key: "mon", name: "Monday" }],
  periodKind: "SEASONS",
  periods: [
    { key: "spring", name: "Spring", days: 28 },
    { key: "frost", name: "Frost", days: 10 },
  ],
};

/**
 * Opens a character, with the world's calendar when one is given.
 *
 * @param character - the character
 * @param calendar - the world's calendar, or `null` for a project without one
 * @param prepare - adds to the project before the character opens
 * @param reading - the person's language, and how the World module names a season in it
 * @returns the view
 */
async function open(character: CharacterJson, calendar: CalendarJson | null, prepare: (host: FakeHost) => void = () => undefined, reading: { readonly language?: string; readonly periodName?: WorldCalendar["periodName"] } = {}) {
  const modules = calendar === null ? [definition] : [definition, fakeService("core.world/calendar@1", { calendar: () => calendar, subscribe: () => () => undefined, periodName: reading.periodName })];
  const host = createFakeHost({ modules, language: reading.language, confirm: () => true });
  host.setExtensions("core.npc/aspects@1", []);
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: { roles: [], expressions: [], relationTypes: [], relations: true, social: true } });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: character });
  prepare(host);
  const view = definition.views.find((entry) => entry.id === "character");
  if (view === undefined) throw new Error("no character view");
  const rendered = await renderView(view, { content: character, module: definition, host, reopen: "mira" });
  await rendered.user.click(rendered.getByRole("tab", { name: reading.language === "de" ? "Soziales" : "Social" }));
  return rendered;
}

/**
 * Reads the birthday the editor holds.
 *
 * @param view - the view
 * @returns the birthday
 */
function birthdayOf(view: { readonly document: { readonly handle: { readonly content: unknown } } }): unknown {
  return ((view.document.handle.content as CharacterJson).values?.social as { readonly birthday?: unknown } | undefined)?.birthday;
}

afterEach(() => cleanup());

describe("the birthday", () => {
  test("starts on the calendar's first season and refuses a day past the season's end", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } } }, CALENDAR);
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "spring", day: 1 }));
    expect(view.getByText("1 to 28")).toBeTruthy();
    const day = view.getByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "29{Enter}");
    expect(await view.findByRole("alert")).toHaveProperty("textContent", "Spring has 28 days. Write a day from 1 to 28.");
    expect(day.getAttribute("aria-invalid")).toBe("true");
    expect(birthdayOf(view)).toEqual({ period: "spring", day: 1 });
    await view.user.clear(day);
    await view.user.type(day, "12{Enter}");
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "spring", day: 12 }));
    expect(view.queryByRole("alert")).toBeNull();
  });

  test("a stored season the calendar no longer has stays chosen, named and stored", async () => {
    const birthday = { period: "harvest", day: 40 };
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday } } }, CALENDAR);
    expect(await view.findByText(/harvest is no longer in your world's calendar/u)).toBeTruthy();
    expect(view.getByText("harvest (not in the calendar)")).toBeTruthy();
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("40");
    await view.user.click(view.getByLabelText("The player can court Mira"));
    await waitFor(() => expect(((view.document.handle.content as CharacterJson).values?.social as { readonly romanceable?: boolean } | undefined)?.romanceable).toBe(true));
    expect(birthdayOf(view)).toEqual(birthday);
  });

  test("a stored day past the season's end is shown and kept", async () => {
    const birthday = { period: "frost", day: 20 };
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday } } }, CALENDAR);
    expect(await view.findByText(/Day 20 is past the end of Frost, which has 10 days now/u)).toBeTruthy();
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("20");
    expect(birthdayOf(view)).toEqual(birthday);
  });

  test("without seasons in the calendar nothing is stored before a season is named, and the person is told what is missing", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } } }, { ...CALENDAR, periods: [] });
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    const season = view.getByLabelText("Season or month");
    expect(view.getByText(/Your world has no seasons or months yet/u)).toBeTruthy();
    expect(birthdayOf(view)).toBeUndefined();
    await view.user.type(season, "春{Enter}");
    expect((await view.findByRole("alert")).textContent).toContain("letters from a to z");
    expect((season as HTMLInputElement).value).toBe("春");
    expect(season.getAttribute("aria-invalid")).toBe("true");
    expect(birthdayOf(view)).toBeUndefined();
    const day = view.getByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "14{Enter}");
    expect(birthdayOf(view)).toBeUndefined();
    await view.user.clear(season);
    await view.user.type(season, "Frühling{Enter}");
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "fruehling", day: 14 }));
    expect(view.queryByRole("alert")).toBeNull();
  });

  test("a birthday without a season yet waits for the person, and is never shown as saved", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } } }, null);
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    await view.user.clear(view.getByRole("textbox", { name: "Day" }));
    await view.user.type(view.getByRole("textbox", { name: "Day" }), "14{Enter}");
    await view.user.type(view.getByLabelText("Season or month"), "春{Enter}");
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("14");
    expect((view.getByLabelText("Season or month") as HTMLInputElement).value).toBe("春");
    await view.user.clear(view.getByLabelText("Season or month"));
    await view.user.type(view.getByLabelText("Season or month"), "spring{Enter}");
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "spring", day: 14 }));
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });

  test("a begun birthday that is put away leaves nothing unsaved", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } } }, null);
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    await view.user.type(view.getByLabelText("Season or month"), "春{Enter}");
    await view.user.click(view.getByRole("button", { name: "Remove birthday" }));
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    await view.user.click(view.getByRole("button", { name: "Add birthday" }));
    expect((view.getByLabelText("Season or month") as HTMLInputElement).value).toBe("");
  });

  test("a birthday that was only begun is put away again, and emptying a stored season changes nothing", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } } }, null);
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    await view.user.click(view.getByRole("button", { name: "Remove birthday" }));
    expect(view.getByRole("button", { name: "Add birthday" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Add birthday" }));
    const season = view.getByLabelText("Season or month");
    await view.user.type(season, "summer{Enter}");
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "summer", day: 1 }));
    await view.user.clear(view.getByLabelText("Season or month"));
    await view.user.tab();
    expect(await view.findByRole("alert")).toBeTruthy();
    expect(birthdayOf(view)).toEqual({ period: "summer", day: 1 });
  });

  test("without a calendar the season is typed", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday: { period: "harvest", day: 40 } } } }, null);
    const season = await view.findByLabelText("Season or month");
    expect((season as HTMLInputElement).value).toBe("harvest");
    await view.user.clear(season);
    await view.user.type(season, "summer{Enter}");
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "summer", day: 40 }));
  });

  test("a refused day left behind never overwrites a birthday that changed meanwhile, and the person decides", async () => {
    const social = { romanceable: false, gifts: [] };
    const view = await open({ key: "mira", values: { social: { ...social, birthday: { period: "frost", day: 5 } } } }, CALENDAR);
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "20");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    act(() => void view.document.handle.change((content) => ({ ...(content as CharacterJson), values: { social: { ...social, birthday: { period: "spring", day: 3 } } } })));
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("20");
    expect(view.getByRole("alert").textContent).toContain("3");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await act(() => view.document.handle.flush());
    expect(birthdayOf(view)).toEqual({ period: "spring", day: 3 });
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "spring", day: 20 }));
    expect(view.queryByRole("alert")).toBeNull();
  });

  test("a refused day says why again when the person comes back to it", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday: { period: "frost", day: 5 } } } }, CALENDAR);
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "20{Enter}");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    expect(view.getByRole("alert").textContent).toBe("Frost has 10 days. Write a day from 1 to 10.");
    expect(view.getByRole("textbox", { name: "Day" }).getAttribute("aria-invalid")).toBe("true");
  });

  test("a lock keeps a begun birthday, and what was typed is there when it opens again", async () => {
    const villager = { key: "villager", values: { romance: {} } } as unknown as CharacterJson;
    const view = await open({ key: "mira", inherits: { archetype: { document: "villager" } } }, null, (host) => {
      host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
    });
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    await view.user.type(view.getByLabelText("Season or month"), "春{Enter}");
    view.host.server.failNext("read", { problem: "network" });
    act(() => void view.host.server.edit("villager", (content) => ({ ...(content as CharacterJson), key: "townsfolk" })));
    expect(await view.findByText(/archetype .* could not be read/iu)).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(view.queryByText(/could not be read/u)).toBeNull());
    expect((view.getByLabelText("Season or month") as HTMLInputElement).value).toBe("春");
  });

  test("a birthday someone else stores does not take a begun one away", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } } }, null);
    await view.user.click(await view.findByRole("button", { name: "Add birthday" }));
    const day = view.getByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "14{Enter}");
    const theirs = { period: "harvest", day: 2 };
    act(() => void view.document.handle.change((content) => ({ ...(content as CharacterJson), values: { social: { romanceable: false, gifts: [], birthday: theirs } } })));
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("14");
    await view.user.type(view.getByLabelText("Season or month"), "spring{Enter}");
    expect(birthdayOf(view)).toEqual(theirs);
    expect(view.getByRole("alert").textContent).toContain("harvest, day 2");
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("2");
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });

  test("a refused day goes when the person takes the archetype's values instead", async () => {
    const villager: CharacterJson = { key: "villager", values: { social: { romanceable: false, gifts: [], birthday: { period: "spring", day: 2 } } } };
    const mira: CharacterJson = { key: "mira", inherits: { archetype: { document: "villager" } }, values: { social: { romanceable: false, gifts: [], birthday: { period: "frost", day: 5 } } } } as unknown as CharacterJson;
    const view = await open(mira, CALENDAR, (host) => {
      host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
    });
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "20{Enter}");
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("button", { name: "Use Villager's again" }));
    expect(await view.findByText("Spring, day 2")).toBeTruthy();
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });

  describe("a day typed while someone else takes the archetype's values", () => {
    const villager: CharacterJson = { key: "villager", values: { social: { romanceable: false, gifts: [], birthday: { period: "spring", day: 2 } } } };
    const mira: CharacterJson = { key: "mira", inherits: { archetype: { document: "villager" } }, values: { social: { romanceable: false, gifts: [], birthday: { period: "frost", day: 5 } } } } as unknown as CharacterJson;

    /**
     * Opens Mira with her own birthday and types a day that Frost does not have.
     *
     * @returns the view
     */
    async function typed() {
      const view = await open(mira, CALENDAR, (host) => {
        host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
      });
      const day = await view.findByRole("textbox", { name: "Day" });
      await view.user.clear(day);
      await view.user.type(day, "20{Enter}");
      return view;
    }

    /**
     * Takes the archetype's values for Mira, as a colleague elsewhere does.
     *
     * @param view - the open character
     * @returns a promise that settles once this tab has heard of it
     */
    async function takeArchetype(view: Awaited<ReturnType<typeof open>>): Promise<void> {
      view.host.server.edit(view.documentId, (content) => ({ ...(content as CharacterJson), values: {} }));
      await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
    }

    test("stays, is asked about, and goes only on the person's word", async () => {
      const view = await typed();
      await takeArchetype(view);
      expect(await view.findByText("Spring, day 2")).toBeTruthy();
      expect((await view.findByRole("alert")).textContent).toContain("You had typed Frost, day 20.");
      expect(view.document.handle.saveState.status).toBe("pending");
      expect(view.queryByRole("button", { name: "Store mine" })).toBeNull();
      await view.user.click(view.getByRole("button", { name: "Discard mine" }));
      expect(view.queryByRole("alert")).toBeNull();
      await act(() => view.document.handle.flush());
      await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
      expect(birthdayOf(view)).toBeUndefined();
    });

    test("is asked about when the person was in another section meanwhile", async () => {
      const view = await typed();
      await view.user.click(view.getByRole("tab", { name: "Profile" }));
      await takeArchetype(view);
      await view.user.click(view.getByRole("tab", { name: "Social" }));
      expect((await view.findByRole("alert")).textContent).toContain("You had typed Frost, day 20.");
      expect(view.document.handle.saveState.status).toBe("pending");
    });

    test("can be stored once the character has its own values again", async () => {
      const view = await typed();
      await view.user.clear(view.getByRole("textbox", { name: "Day" }));
      await view.user.type(view.getByRole("textbox", { name: "Day" }), "8");
      await takeArchetype(view);
      expect((await view.findByRole("alert")).textContent).toContain("You had typed Frost, day 8.");
      await view.user.click(view.getByRole("button", { name: "Customize" }));
      await view.user.click(await view.findByRole("button", { name: "Store mine" }));
      await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "frost", day: 8 }));
      expect(view.queryByRole("alert")).toBeNull();
    });

    test("goes with the person's own reset after the question", async () => {
      const view = await typed();
      await takeArchetype(view);
      await view.findByRole("alert");
      await view.user.click(view.getByRole("button", { name: "Customize" }));
      await view.user.click(await view.findByRole("button", { name: "Use Villager's again" }));
      await waitFor(() => expect(view.queryByRole("alert")).toBeNull());
      await act(() => view.document.handle.flush());
      await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    });
  });

  test("a refused day waits through a lock and is there when it opens again", async () => {
    const villager = { key: "villager", values: { romance: {} } } as unknown as CharacterJson;
    const mira = { key: "mira", inherits: { archetype: { document: "villager" } }, values: { social: { romanceable: false, gifts: [], birthday: { period: "frost", day: 5 } } } } as unknown as CharacterJson;
    const view = await open(mira, CALENDAR, (host) => {
      host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
    });
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "20{Enter}");
    view.host.server.failNext("read", { problem: "network" });
    act(() => void view.host.server.edit("villager", (content) => ({ ...(content as CharacterJson), key: "townsfolk" })));
    expect(await view.findByText(/archetype .* could not be read/iu)).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(view.queryByText(/could not be read/u)).toBeNull());
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("20");
  });

  test("a refused day is not stored in a season someone else chose meanwhile, and the person decides", async () => {
    const social = { romanceable: false, gifts: [] };
    const view = await open({ key: "mira", values: { social: { ...social, birthday: { period: "frost", day: 5 } } } }, CALENDAR);
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "20");
    act(() => void view.document.handle.change((content) => ({ ...(content as CharacterJson), values: { social: { ...social, birthday: { period: "spring", day: 5 } } } })));
    await view.user.tab();
    expect(birthdayOf(view)).toEqual({ period: "spring", day: 5 });
    expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("20");
    expect(view.getByRole("alert").textContent).toContain("Spring, day 5");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await act(() => view.document.handle.flush());
    expect(birthdayOf(view)).toEqual({ period: "spring", day: 5 });
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "spring", day: 20 }));
    expect(view.queryByRole("alert")).toBeNull();
  });

  test("a refused day is stored without a question once the person chooses a season it fits", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday: { period: "frost", day: 5 } } } }, CALENDAR);
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "20{Enter}");
    expect(view.getByRole("alert")).toBeTruthy();
    await view.user.click(view.getByRole("combobox", { name: "Season" }));
    await view.user.click(await view.findByRole("option", { name: "Spring" }));
    await waitFor(() => expect(birthdayOf(view)).toMatchObject({ period: "spring" }));
    expect(view.queryByRole("alert")).toBeNull();
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    await act(() => view.document.handle.flush());
    expect(birthdayOf(view)).toEqual({ period: "spring", day: 20 });
  });

  test("without a calendar a season and a day typed one after the other are both stored", async () => {
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday: { period: "harvest", day: 4 } } } }, null);
    const day = await view.findByRole("textbox", { name: "Day" });
    await view.user.clear(day);
    await view.user.type(day, "x{Enter}");
    const season = view.getByLabelText("Season or month");
    await view.user.clear(season);
    await view.user.type(season, "summer{Enter}");
    await view.user.type(day, "{Backspace}12{Enter}");
    expect(birthdayOf(view)).toEqual({ period: "summer", day: 12 });
    expect(view.queryByRole("alert")).toBeNull();
  });

  describe("removed by someone else while a person types", () => {
    const SOCIAL = { romanceable: false, gifts: [] };

    /**
     * Opens Mira, born on the fifth of Frost, and types another day without storing it.
     *
     * @param text - the typed day
     * @param calendar - the world's calendar, or `null` for a project without one
     * @returns the view
     */
    async function typing(text: string, calendar: CalendarJson | null = CALENDAR) {
      const view = await open({ key: "mira", values: { social: { ...SOCIAL, birthday: { period: "frost", day: 5 } } } }, calendar);
      const day = await view.findByRole("textbox", { name: "Day" });
      await view.user.clear(day);
      await view.user.type(day, text);
      return view;
    }

    /**
     * Stores Mira's social values as someone else does.
     *
     * @param view - the view
     * @param birthday - the birthday, if any
     */
    function theirs(view: Awaited<ReturnType<typeof open>>, birthday?: { readonly period: string; readonly day: number }): void {
      act(() => void view.document.handle.change((content) => ({ ...(content as CharacterJson), values: { social: { ...SOCIAL, ...(birthday === undefined ? {} : { birthday }) } } })));
    }

    test("the person is told and can store theirs", async () => {
      const view = await typing("7");
      theirs(view);
      expect(view.getByRole("alert").textContent).toBe("The birthday was removed in the meantime. You had typed Frost, day 7.");
      expect(view.queryByRole("button", { name: "Add birthday" })).toBeNull();
      expect(view.document.handle.saveState.status).toBe("pending");
      await view.user.click(view.getByRole("tab", { name: "Profile" }));
      await act(() => view.document.handle.flush());
      expect(birthdayOf(view)).toBeUndefined();
      await view.user.click(view.getByRole("tab", { name: "Social" }));
      await view.user.click(view.getByRole("button", { name: "Store mine" }));
      expect(birthdayOf(view)).toEqual({ period: "frost", day: 7 });
      expect(view.queryByRole("alert")).toBeNull();
      await act(() => view.document.handle.flush());
      await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    });

    test("the person can drop theirs, and focus stays on the page", async () => {
      const view = await typing("7");
      theirs(view);
      await view.user.click(view.getByRole("button", { name: "Discard mine" }));
      expect(birthdayOf(view)).toBeUndefined();
      expect(document.activeElement).toBe(view.getByRole("button", { name: "Add birthday" }));
      await act(() => view.document.handle.flush());
      await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    });

    test("a day that does not fit says why instead of offering to store it", async () => {
      const view = await typing("20{Enter}");
      theirs(view);
      expect(view.getByRole("alert").textContent).toContain("Frost has 10 days.");
      expect(view.queryByRole("button", { name: "Store mine" })).toBeNull();
      expect(view.getByRole("button", { name: "Discard mine" })).toBeTruthy();
    });

    test("the person is told when they come back to the section", async () => {
      const view = await typing("20{Enter}");
      await view.user.click(view.getByRole("tab", { name: "Profile" }));
      theirs(view);
      await view.user.click(view.getByRole("tab", { name: "Social" }));
      expect(view.getByRole("alert").textContent).toContain("You had typed Frost, day 20.");
    });

    test("a birthday stored since is named, and gives way only to the person's word", async () => {
      const view = await typing("7");
      theirs(view);
      theirs(view, { period: "spring", day: 3 });
      expect(view.getByRole("alert").textContent).toBe("A birthday was stored in the meantime: Spring, day 3. You had typed Frost, day 7.");
      expect(birthdayOf(view)).toEqual({ period: "spring", day: 3 });
      await view.user.click(view.getByRole("button", { name: "Store mine" }));
      expect(birthdayOf(view)).toEqual({ period: "frost", day: 7 });
    });

    test("without a calendar a half-typed season goes on as a birthday being added", async () => {
      const view = await open({ key: "mira", values: { social: { ...SOCIAL, birthday: { period: "frost", day: 5 } } } }, null);
      const season = await view.findByLabelText("Season or month");
      await view.user.clear(season);
      await view.user.type(season, "春");
      theirs(view);
      expect(view.getByRole("alert").textContent).toContain("You had typed 春, day 5.");
      await view.user.click(view.getByRole("button", { name: "Store mine" }));
      expect(birthdayOf(view)).toBeUndefined();
      expect((view.getByLabelText("Season or month") as HTMLInputElement).value).toBe("春");
      expect((view.getByRole("textbox", { name: "Day" }) as HTMLInputElement).value).toBe("5");
    });

    test("nothing is asked when nothing was typed, or when the person removes it", async () => {
      const untouched = await open({ key: "mira", values: { social: { ...SOCIAL, birthday: { period: "frost", day: 5 } } } }, CALENDAR);
      await untouched.findByRole("textbox", { name: "Day" });
      theirs(untouched);
      expect(untouched.queryByRole("alert")).toBeNull();
      expect(untouched.getByRole("button", { name: "Add birthday" })).toBeTruthy();
      cleanup();
      const view = await typing("20{Enter}");
      await view.user.click(view.getByRole("button", { name: "Remove birthday" }));
      expect(birthdayOf(view)).toBeUndefined();
      expect(view.queryByRole("alert")).toBeNull();
      await act(() => view.document.handle.flush());
      await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    });
  });

  test("the seasons read as everywhere in the world's settings, and their keys are what is stored", async () => {
    const birthday = { period: "spring", day: 2 };
    const periodName = (period: { readonly key: string; readonly name: string }, language: string): string => (language === "de" && period.name === "Spring" ? "Frühling" : period.name);
    const view = await open({ key: "mira", values: { social: { romanceable: false, gifts: [], birthday } } }, CALENDAR, () => undefined, { language: "de", periodName });
    const season = await view.findByRole("combobox", { name: "Jahreszeit" });
    expect(season.textContent).toBe("Frühling");
    await view.user.click(season);
    await view.user.click(await view.findByRole("option", { name: "Frost" }));
    await waitFor(() => expect(birthdayOf(view)).toEqual({ period: "frost", day: 2 }));
    await view.user.click(season);
    await view.user.click(await view.findByRole("option", { name: "Frühling" }));
    await waitFor(() => expect(birthdayOf(view)).toEqual(birthday));
    const day = view.getByRole("textbox", { name: "Tag" });
    await view.user.clear(day);
    await view.user.type(day, "29{Enter}");
    expect(view.getByRole("alert").textContent).toContain("Frühling");
  });
});
