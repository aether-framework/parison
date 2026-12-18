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

import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { CalendarJson, WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { EMPTY_SETTINGS, PLAIN_CALENDAR } from "../model/time.ts";
import { WORLD } from "../model/world.ts";
import { changeVariable } from "./edits.ts";
import { WorldSettingsView } from "./WorldSettingsView.tsx";

/** A calendar a module offers: long summer days and two seasons. */
const SUMMER: CalendarJson = {
  ...PLAIN_CALENDAR,
  day: { start: 300, end: 1560 },
  periodKind: "SEASONS",
  periods: [
    { key: "summer", name: "Summer", days: 30 },
    { key: "winter", name: "Winter", days: 30 },
  ],
};

/**
 * Renders the settings view over the given content.
 *
 * @param content - the stored world
 * @param confirm - the answer to every question the view asks
 * @param language - the person's language; its heading is `question`
 * @param question - the view's heading in that language
 * @returns the rendered view
 */
async function renderSettings(content: unknown = EMPTY_SETTINGS, confirm = true, language = "en", question = "How your game's world works"): Promise<Awaited<ReturnType<typeof renderView<unknown>>>> {
  const host = createFakeHost({
    modules: [definition],
    confirm,
    language,
    extensions: {
      "core.world/calendar-presets@1": [
        { contributor: "core.world", data: { name: "plain", title: { text: "Plain week", translations: {} }, calendar: PLAIN_CALENDAR } },
        { contributor: "acme.calendars", data: { name: "summer", title: { text: "Long summer", translations: {} }, calendar: SUMMER } },
      ],
    },
  });
  const view = await renderView(WorldSettingsView, { documentType: WORLD, content, module: definition, host });
  await view.findByRole("heading", { name: question });
  return view;
}

/**
 * Reads the stored settings.
 *
 * @param view - the rendered view
 * @returns the settings
 */
function stored(view: Awaited<ReturnType<typeof renderView<unknown>>>): WorldSettingsJson {
  return view.content() as WorldSettingsJson;
}

describe("the world settings", () => {
  afterEach(cleanup);

  test("a day running past midnight is typed, and a time that is not one never reaches the settings", async () => {
    const view = await renderSettings();
    const start = view.getByLabelText("Day starts at") as HTMLInputElement;
    await view.user.clear(start);
    await view.user.type(start, "06:00");
    await waitFor(() => expect(stored(view).calendar.day).toEqual({ start: 360, end: 1440 }));
    const end = view.getByLabelText("Day ends at") as HTMLInputElement;
    await view.user.clear(end);
    await view.user.type(end, "02:00");
    await waitFor(() => expect(stored(view).calendar.day).toEqual({ start: 360, end: 1560 }));
    expect(view.getByText("02:00 next day")).toBeTruthy();

    await view.user.clear(end);
    await view.user.type(end, "25:00");
    await view.user.tab();
    expect(view.getByText("Type a time like 06:00.")).toBeTruthy();
    expect(end.value).toBe("25:00");
    expect(stored(view).calendar.day).toEqual({ start: 360, end: 1560 });
  });

  test("weekdays are renamed, added and never all removed", async () => {
    const view = await renderSettings();
    const monday = view.getByLabelText("Name of day 1") as HTMLInputElement;
    await view.user.clear(monday);
    expect(view.getByText("Type a name.")).toBeTruthy();
    await view.user.type(monday, "Moonday");
    await waitFor(() => expect(stored(view).calendar.weekdays[0]).toEqual({ key: "monday", name: "Moonday" }));
    await view.user.click(view.getByRole("button", { name: "Add a day" }));
    await waitFor(() => expect(stored(view).calendar.weekdays).toHaveLength(8));
    expect(new Set(stored(view).calendar.weekdays.map((day) => day.key)).size).toBe(8);
  });

  test.each([
    { language: "de", question: "Wie die Welt deines Spiels funktioniert", first: "Montag", last: "Sonntag", season: "Sommer" },
    { language: "ja", question: "ゲームの世界のしくみ", first: "月曜日", last: "日曜日", season: "夏" },
  ])("names nobody changed read in the person's language ($language) and store nothing until they are typed", async ({ language, question, first, last, season }) => {
    const world = { ...EMPTY_SETTINGS, calendar: SUMMER };
    const view = await renderSettings(world, false, language, question);
    const monday = view.getByDisplayValue(first) as HTMLInputElement;
    expect(view.getByDisplayValue(last)).toBeTruthy();
    for (const name of [first, last, season]) {
      await view.user.click(view.getByDisplayValue(name));
      await view.user.keyboard("{Enter}");
      await view.user.tab();
    }
    expect(view.queryByDisplayValue("Monday")).toBeNull();
    expect(view.getByRole("button", { name: new RegExp(first, "u") })).toBeTruthy();
    expect(stored(view)).toEqual(world);

    await view.user.clear(monday);
    await view.user.type(monday, "Mondays");
    await waitFor(() => expect(stored(view).calendar.weekdays[0]).toEqual({ key: "monday", name: "Mondays" }));
    expect(monday.value).toBe("Mondays");
    await view.user.clear(monday);
    await view.user.type(monday, first);
    await waitFor(() => expect(stored(view).calendar.weekdays[0]).toEqual({ key: "monday", name: first }));
    expect(monday.value).toBe(first);
  });

  test("flags and variables get names in code that are checked and never shared", async () => {
    const view = await renderSettings();
    await view.user.click(view.getByRole("button", { name: "Add a flag" }));
    await view.user.click(view.getByRole("button", { name: "Add a variable" }));
    await waitFor(() => expect(stored(view).variables).toHaveLength(1));
    const flag = stored(view).flags[0];
    expect(flag).toMatchObject({ description: "", start: false });
    const first = flag?.key ?? "";
    expect(first).toMatch(/^flag_[0-9a-f]{6}$/u);
    expect(flag?.id).not.toBe(stored(view).variables[0]?.id);

    const keys = view.getAllByLabelText("Name in code") as HTMLInputElement[];
    await view.user.clear(keys[1] as HTMLInputElement);
    await view.user.type(keys[1] as HTMLInputElement, first);
    expect(view.getByText("Another flag or variable already has this name.")).toBeTruthy();
    await view.user.clear(keys[0] as HTMLInputElement);
    await view.user.type(keys[0] as HTMLInputElement, "Met Mayor");
    expect(view.getByText("Start with a lower-case letter; then letters, digits and _.")).toBeTruthy();
    expect(stored(view).flags[0]?.key).toBe(first);
    expect(stored(view).variables[0]?.key).not.toBe(first);

    await view.user.click(view.getByRole("button", { name: `Remove ${first}` }));
    await waitFor(() => expect(stored(view).flags).toHaveLength(0));
    expect(stored(view).variables).toHaveLength(1);
  });

  test("seasons are added, and taking them away asks first", async () => {
    const view = await renderSettings();
    expect(view.getByText(/Without seasons or months/)).toBeTruthy();
    await view.user.click(view.getByRole("radio", { name: "Seasons" }));
    await waitFor(() => expect(stored(view).calendar.periods).toHaveLength(1));
    expect(stored(view).calendar.periodKind).toBe("SEASONS");
    expect(view.getByText("A year has 28 days.")).toBeTruthy();
    await view.user.click(view.getByRole("radio", { name: "Neither" }));
    await waitFor(() => expect(stored(view).calendar.periods).toHaveLength(0));
  });

  test("a preset replaces the calendar and keeps what the game remembers", async () => {
    const view = await renderSettings({ ...EMPTY_SETTINGS, flags: [{ id: "f1", key: "met_mayor", description: "Met the mayor", start: true }] });
    expect(view.getByRole("button", { name: /Plain week/ }).getAttribute("aria-pressed")).toBe("true");
    await view.user.click(view.getByRole("button", { name: "Long summer" }));
    await waitFor(() => expect(stored(view).calendar).toEqual(SUMMER));
    expect(stored(view).flags).toHaveLength(1);
  });

  test("settings this view cannot read are shown as such and never replaced", async () => {
    const strange = { calendar: "lunar", flags: 3 };
    const view = await renderSettings(strange);
    expect(view.getByText(/stored in a form this view does not know/)).toBeTruthy();
    expect(view.queryAllByRole("textbox")).toHaveLength(0);
    expect(view.content()).toEqual(strange);
  });

  /**
   * Presses a button while the person is cut off, lets someone else change the world meanwhile, and waits until both
   * changes are stored.
   *
   * @param view - the rendered view
   * @param mine - what the person does
   * @param theirs - what the other person stored meanwhile
   * @returns the world on the server
   */
  async function bothChange(
    view: Awaited<ReturnType<typeof renderSettings>>,
    mine: () => Promise<void>,
    theirs: (settings: WorldSettingsJson) => WorldSettingsJson,
  ): Promise<WorldSettingsJson> {
    const release = view.host.server.hold("save");
    await mine();
    view.host.server.edit(view.documentId, (content) => theirs(content as WorldSettingsJson));
    release();
    await view.document.handle.flush();
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    return view.host.server.get(view.documentId)?.content as WorldSettingsJson;
  }

  test("two people who each add a flag keep both, under names of their own", async () => {
    const one = await renderSettings();
    await one.user.click(one.getByRole("button", { name: "Add a flag" }));
    const theirs = stored(one).flags;
    cleanup();
    const view = await renderSettings();
    const world = await bothChange(
      view,
      () => view.user.click(view.getByRole("button", { name: "Add a flag" })),
      (settings) => ({ ...settings, flags: theirs }),
    );
    expect(world.flags).toHaveLength(2);
    expect(new Set(world.flags.map((flag) => flag.key)).size).toBe(2);
  });

  test("two people who gave two flags the same name are told, and renaming one stores both", async () => {
    const view = await renderSettings({ ...EMPTY_SETTINGS, flags: [{ id: "f1", key: "first", description: "", start: false }] });
    const release = view.host.server.hold("save");
    const name = view.getByLabelText("Name in code");
    await view.user.clear(name);
    await view.user.type(name, "met_mayor");
    view.host.server.edit(view.documentId, (content) => {
      const settings = content as WorldSettingsJson;
      return { ...settings, flags: [...settings.flags, { id: "f2", key: "met_mayor", description: "Theirs", start: true }] };
    });
    release();
    await view.document.handle.flush();
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("review"), { timeout: patience(5000) });
    expect(JSON.stringify(view.document.review)).toContain("met_mayor");
    const mine = view.getAllByLabelText("Name in code").at(0) as HTMLInputElement;
    await view.user.clear(mine);
    await view.user.type(mine, "met_smith");
    await view.document.handle.flush();
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    const world = view.host.server.get(view.documentId)?.content as WorldSettingsJson;
    expect(world.flags.map((flag) => flag.key).sort()).toEqual(["met_mayor", "met_smith"]);
  });

  const integer: WorldSettingsJson["variables"][number] = { id: "v", key: "coins", type: "INTEGER", description: "", start: { integer: 0 } };
  const text: WorldSettingsJson["variables"][number] = { ...integer, type: "TEXT", start: { text: "0" } };
  const five: WorldSettingsJson["variables"][number] = { ...integer, start: { integer: 5 } };
  const other: WorldSettingsJson["variables"][number] = { id: "w", key: "debt", type: "INTEGER", description: "", start: { integer: 0 } };
  for (const [who, mine, theirs] of [
    ["the type here and the start value there", text, five],
    ["the start value here and the type there", five, text],
  ] as const) {
    for (const choice of ["mine", "theirs"] as const) {
      test(`two people who change ${who} decide about both as one value, for ${choice}`, async () => {
        const view = await renderSettings({ ...EMPTY_SETTINGS, variables: [integer, other] });
        const release = view.host.server.hold("save");
        const change = (settings: WorldSettingsJson, next: WorldSettingsJson["variables"][number]): WorldSettingsJson => changeVariable(settings, "v", { type: next.type, start: next.start });
        act(() => void view.document.handle.change((content) => changeVariable(change(content as WorldSettingsJson, mine), "w", { start: { integer: 7 } }), { label: "Change" }));
        view.host.server.edit(view.documentId, (content) => change(content as WorldSettingsJson, theirs));
        release();
        await act(() => view.document.handle.flush());
        await waitFor(() => expect(view.document.handle.conflicts).toHaveLength(1), { timeout: patience(5000) });
        expect(view.queryByText(/does not know/u)).toBeNull();
        act(() => (choice === "mine" ? view.document.handle.conflicts[0]?.keepMine() : view.document.handle.conflicts[0]?.takeTheirs()));
        await act(() => view.document.handle.flush());
        await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
        const stored = view.host.server.get(view.documentId)?.content as WorldSettingsJson;
        expect(stored.variables).toEqual([choice === "mine" ? mine : theirs, { ...other, start: { integer: 7 } }]);
      });
    }
  }

  test("a weekday someone else renames or adds stays while a day is added here", async () => {
    const view = await renderSettings();
    const world = await bothChange(
      view,
      () => view.user.click(view.getByRole("button", { name: "Add a day" })),
      (settings) => ({
        ...settings,
        calendar: { ...settings.calendar, weekdays: [...settings.calendar.weekdays.map((day) => (day.key === "monday" ? { ...day, name: "Moonday" } : day)), { key: "theirs", name: "Theirday" }] },
      }),
    );
    expect(world.calendar.weekdays[0]?.name).toBe("Moonday");
    expect(world.calendar.weekdays).toHaveLength(9);
    expect(world.calendar.weekdays.some((day) => day.key === "theirs")).toBe(true);
  });

  test("a season's length and a variant change here while someone else changes another one", async () => {
    const view = await renderSettings({ ...EMPTY_SETTINGS, calendar: SUMMER, bindings: [{ dimension: "season", source: "PERIOD" }] });
    const world = await bothChange(
      view,
      async () => {
        const days = view.getAllByLabelText("Days").at(0) as HTMLInputElement;
        await view.user.clear(days);
        await view.user.type(days, "45");
        await view.user.click(view.getByRole("button", { name: "Add a variant" }));
      },
      (settings) => ({
        ...settings,
        calendar: { ...settings.calendar, periods: settings.calendar.periods.map((period) => (period.key === "winter" ? { ...period, days: 60 } : period)) },
        bindings: [...settings.bindings, { dimension: "day", source: "WEEKDAY" }],
      }),
    );
    expect(world.calendar.periods.map((period) => period.days)).toEqual([45, 60]);
    expect(world.bindings.map((binding) => binding.dimension)).toEqual(expect.arrayContaining(["season", "day"]));
    expect(world.bindings).toHaveLength(3);
  });

  test("removing a weekday or a season asks first, and its name in code is never given again", async () => {
    const view = await renderSettings({ ...EMPTY_SETTINGS, calendar: SUMMER });
    await view.user.click(view.getByRole("button", { name: "Add a day" }));
    const day = stored(view).calendar.weekdays.at(-1)?.key;
    await view.user.click(view.getByRole("button", { name: "Remove New day" }));
    await waitFor(() => expect(stored(view).calendar.weekdays).toHaveLength(7));
    await view.user.click(view.getByRole("button", { name: "Add a day" }));
    await waitFor(() => expect(stored(view).calendar.weekdays).toHaveLength(8));
    expect(stored(view).calendar.weekdays.at(-1)?.key).not.toBe(day);
    await view.user.click(view.getByRole("button", { name: "Add a season" }));
    const season = stored(view).calendar.periods.at(-1)?.key;
    await view.user.click(view.getByRole("button", { name: "Remove New season" }));
    await waitFor(() => expect(stored(view).calendar.periods).toHaveLength(2));
    await view.user.click(view.getByRole("button", { name: "Add a season" }));
    await waitFor(() => expect(stored(view).calendar.periods).toHaveLength(3));
    expect(stored(view).calendar.periods.at(-1)?.key).not.toBe(season);
  });

  test("a weekday or a season stays when the person does not confirm", async () => {
    const view = await renderSettings({ ...EMPTY_SETTINGS, calendar: SUMMER }, false);
    await view.user.click(view.getByRole("button", { name: "Remove Monday" }));
    await view.user.click(view.getByRole("button", { name: "Remove Winter" }));
    expect(stored(view).calendar).toEqual(SUMMER);
  });

  test("a variant follows a flag only once the flag is picked, as the server takes no other", async () => {
    const view = await renderSettings({
      ...EMPTY_SETTINGS,
      flags: [{ id: "f1", key: "met_mayor", description: "Met the mayor", start: true }],
      bindings: [{ dimension: "town", source: "PERIOD" }],
    });
    await view.user.click(view.getByRole("combobox", { name: "Follows" }));
    await view.user.click(await view.findByRole("option", { name: "A flag" }));
    expect(stored(view).bindings).toEqual([{ dimension: "town", source: "PERIOD" }]);
    expect(view.getByText("Stored once you pick one.")).toBeTruthy();
    await view.user.click(view.getByRole("combobox", { name: "Which flag" }));
    await view.user.click(await view.findByRole("option", { name: "Met the mayor" }));
    await waitFor(() => expect(stored(view).bindings).toEqual([{ dimension: "town", source: "FLAG", name: "f1" }]));
  });

  test("a variant keeps the place of the cursor while its name is typed", async () => {
    const view = await renderSettings({ ...EMPTY_SETTINGS, bindings: [{ dimension: "town", source: "PERIOD" }, { dimension: "day", source: "WEEKDAY" }] });
    const field = view.getAllByLabelText("Variant of the maps").at(0) as HTMLInputElement;
    await view.user.type(field, "hall");
    expect(document.activeElement).toBe(field);
    await waitFor(() => expect(stored(view).bindings).toEqual([{ dimension: "townhall", source: "PERIOD" }, { dimension: "day", source: "WEEKDAY" }]));
  });
});
