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
 * A person types in an entry of the world settings while someone else deletes it: the text stays, and they choose.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { EMPTY_SETTINGS } from "../model/time.ts";
import { WORLD } from "../model/world.ts";
import { WorldSettingsView } from "./WorldSettingsView.tsx";

/** Who deletes. */
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

/** A world with two of everything. */
const FULL: WorldSettingsJson = {
  ...EMPTY_SETTINGS,
  calendar: { ...EMPTY_SETTINGS.calendar, periodKind: "SEASONS", periods: [{ key: "wet", name: "Wet", days: 10 }, { key: "dry", name: "Dry", days: 20 }, { key: "cold", name: "Cold", days: 30 }] },
  flags: [{ id: "f1", key: "met_mayor", description: "Met", start: true }, { id: "f2", key: "bridge", description: "Bridge", start: false }],
  variables: [{ id: "v1", key: "coins", type: "INTEGER", description: "Coins", start: { integer: 7 } }, { id: "v2", key: "debt", type: "INTEGER", description: "Debt", start: { integer: 1 } }],
  bindings: [{ dimension: "season", source: "PERIOD" }, { dimension: "day", source: "WEEKDAY" }],
};

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView<unknown>>>;

/**
 * Renders the settings.
 *
 * @param language - the person's language
 * @returns the view
 */
async function open(language = "en"): Promise<View> {
  const host = createFakeHost({ modules: [definition], confirm: true, language, extensions: {} });
  const view = await renderView(WorldSettingsView, { documentType: WORLD, content: FULL, module: definition, host });
  await waitFor(() => expect(view.getAllByRole("textbox").length).toBeGreaterThan(5));
  return view;
}

/**
 * Lets Jona change the stored world, and the change arrive.
 *
 * @param view - the view
 * @param change - what Jona does
 */
async function jona(view: View, change: (settings: WorldSettingsJson) => WorldSettingsJson): Promise<void> {
  await act(async () => {
    await view.document.handle.flush();
  });
  view.host.server.edit(view.documentId, (content) => change(content as WorldSettingsJson), JONA);
  await view.document.refresh();
}

/** One kind of entry: the field typed in, what is typed, how it is deleted, and what it is with the text. */
interface Kind {
  /** What it is. */
  readonly name: string;
  /** What the field shows before. */
  readonly shows: string;
  /** Deletes the entry. */
  readonly remove: (settings: WorldSettingsJson) => WorldSettingsJson;
  /** The text typed instead. */
  readonly types: string;
  /** Reads the list the entry is in. */
  readonly list: (settings: WorldSettingsJson) => readonly unknown[];
  /** The list once the person kept the entry. */
  readonly kept: readonly unknown[];
}

const days = FULL.calendar.weekdays;
const periods = FULL.calendar.periods;

const KINDS: readonly Kind[] = [
  { name: "a flag's description", shows: "Met", types: "Met the mayor", remove: (world) => ({ ...world, flags: world.flags.slice(1) }), list: (world) => world.flags, kept: [{ ...FULL.flags[0], description: "Met the mayor" }, FULL.flags[1]] },
  { name: "a flag's name in code", shows: "met_mayor", types: "saw_mayor", remove: (world) => ({ ...world, flags: world.flags.slice(1) }), list: (world) => world.flags, kept: [{ ...FULL.flags[0], key: "saw_mayor" }, FULL.flags[1]] },
  { name: "a variable's description", shows: "Coins", types: "Gold", remove: (world) => ({ ...world, variables: world.variables.slice(1) }), list: (world) => world.variables, kept: [{ ...FULL.variables[0], description: "Gold" }, FULL.variables[1]] },
  { name: "a variable's start", shows: "7", types: "42", remove: (world) => ({ ...world, variables: world.variables.slice(1) }), list: (world) => world.variables, kept: [{ ...FULL.variables[0], start: { integer: 42 } }, FULL.variables[1]] },
  { name: "a weekday", shows: "Tuesday", types: "Twosday", remove: (world) => ({ ...world, calendar: { ...world.calendar, weekdays: world.calendar.weekdays.filter((day) => day.key !== "tuesday") } }), list: (world) => world.calendar.weekdays, kept: days.map((day) => (day.key === "tuesday" ? { ...day, name: "Twosday" } : day)) },
  { name: "a season", shows: "Dry", types: "Dust", remove: (world) => ({ ...world, calendar: { ...world.calendar, periods: world.calendar.periods.filter((period) => period.key !== "dry") } }), list: (world) => world.calendar.periods, kept: periods.map((period) => (period.key === "dry" ? { ...period, name: "Dust" } : period)) },
  { name: "a map variant", shows: "season", types: "weather", remove: (world) => ({ ...world, bindings: world.bindings.slice(1) }), list: (world) => world.bindings, kept: [{ dimension: "weather", source: "PERIOD" }, FULL.bindings[1]] },
];

/**
 * Finds the field that shows a text.
 *
 * @param view - the view
 * @param text - the text
 * @returns the field
 */
function field(view: View, text: string): HTMLInputElement {
  return view.getByDisplayValue(text) as HTMLInputElement;
}

describe("typing in an entry someone else deletes", () => {
  afterEach(cleanup);

  for (const kind of KINDS) {
    for (const when of ["before anything is typed", "in the middle of the text"] as const) {
      test(`${kind.name}, deleted ${when}: the text stays, typing goes on, and keeping it stores all of it at its place`, async () => {
        const view = await open();
        const box = field(view, kind.shows);
        await view.user.clear(box);
        const typedBefore = when === "before anything is typed" ? "" : kind.types.slice(0, -1);
        if (typedBefore !== "") await view.user.type(box, typedBefore);
        await jona(view, kind.remove);
        expect(box.isConnected).toBe(true);
        expect(view.getByText("Jona deleted this while you were working on it.")).toBeTruthy();
        expect(document.activeElement).toBe(box);
        await view.user.keyboard(kind.types.slice(typedBefore.length));
        expect(box.value).toBe(kind.types);
        expect(kind.list(view.content() as WorldSettingsJson)).toHaveLength(kind.kept.length - 1);
        await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
        expect(document.activeElement).toBe(field(view, kind.types));
        await act(async () => void (await view.document.handle.flush()));
        expect(kind.list(view.host.server.get(view.documentId)?.content as WorldSettingsJson)).toEqual(kind.kept);
        expect(view.queryByText(/deleted this while/u)).toBeNull();
      });
    }

    test(`${kind.name}: letting it go leaves it deleted, and nothing asks again`, async () => {
      const view = await open();
      const box = field(view, kind.shows);
      await view.user.clear(box);
      await view.user.type(box, kind.types);
      await jona(view, kind.remove);
      await view.user.click(view.getByRole("button", { name: "Leave it deleted" }));
      expect(box.isConnected).toBe(false);
      expect(view.document.handle.conflicts).toHaveLength(0);
      await act(async () => void (await view.document.handle.flush()));
      expect(kind.list(view.host.server.get(view.documentId)?.content as WorldSettingsJson)).toHaveLength(kind.kept.length - 1);
    });

    test(`${kind.name}, deleted before the text is saved: the same choice, at its place`, async () => {
      const view = await open();
      const release = view.host.server.hold("save");
      const box = field(view, kind.shows);
      await view.user.clear(box);
      await view.user.type(box, kind.types);
      view.host.server.edit(view.documentId, (content) => kind.remove(content as WorldSettingsJson), JONA);
      release();
      await act(async () => void (await view.document.handle.flush()));
      expect(field(view, kind.types).isConnected).toBe(true);
      // A variant with another name is another variant to the merge: it stays without a question.
      if (kind.name !== "a map variant") await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
      await act(async () => void (await view.document.handle.flush()));
      expect([...kind.list(view.host.server.get(view.documentId)?.content as WorldSettingsJson)]).toEqual(expect.arrayContaining([...kind.kept]));
    });
  }

  test("a variant someone else renames asks like a deleted one, and adds no ghost row beside the renamed one", async () => {
    const view = await open();
    const box = field(view, "season");
    await view.user.click(box);
    await jona(view, (world) => ({ ...world, bindings: [{ dimension: "weather", source: "PERIOD" }, ...world.bindings.slice(1)] }));
    expect(view.getByText(/Jona deleted this while/u)).toBeTruthy();
    expect(box.isConnected).toBe(true);
    await view.user.keyboard("s");
    await view.user.click(view.getByRole("button", { name: "Leave it deleted" }));
    await act(async () => void (await view.document.handle.flush()));
    expect((view.host.server.get(view.documentId)?.content as WorldSettingsJson).bindings).toEqual([{ dimension: "weather", source: "PERIOD" }, FULL.bindings[1]]);
    expect(view.document.handle.conflicts).toHaveLength(0);
  });

  test("a flag whose name in code another flag has by now says so at the question, and cannot be kept until it is changed", async () => {
    const view = await open();
    await view.user.type(field(view, "Met"), " the mayor");
    await jona(view, (world) => ({ ...world, flags: [{ id: "f3", key: "met_mayor", description: "Other", start: false }, ...world.flags.slice(1)] }));
    expect(view.getByText("Jona deleted this while you were working on it.")).toBeTruthy();
    expect(view.getAllByText(/already has this name/iu).length).toBeGreaterThan(1);
    expect((view.getByRole("button", { name: "Keep it with my text" }) as HTMLButtonElement).disabled).toBe(true);
    // The rest of the document goes on saving while the question waits.
    await view.user.type(field(view, "Coins"), "x");
    await act(async () => void (await view.document.handle.flush()));
    expect((view.host.server.get(view.documentId)?.content as WorldSettingsJson).variables[0]?.description).toBe("Coinsx");
  });

  test("the name in code of a flag someone else deleted can be changed at the question, and keeping it then stores all of it", async () => {
    const view = await open();
    const box = field(view, "Met");
    await view.user.type(box, " the mayor");
    await jona(view, (world) => ({ ...world, flags: [{ id: "f3", key: "met_mayor", description: "Other", start: false }, ...world.flags.slice(1)] }));
    const key = view.getAllByDisplayValue("met_mayor")[1] as HTMLInputElement;
    await view.user.clear(key);
    await view.user.type(key, "met_the_mayor");
    expect(view.queryByText(/already has this name/iu)).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    await act(async () => void (await view.document.handle.flush()));
    const flags = (view.host.server.get(view.documentId)?.content as WorldSettingsJson).flags;
    expect(flags.map((flag) => [flag.key, flag.description]).sort()).toEqual([["bridge", "Bridge"], ["met_mayor", "Other"], ["met_the_mayor", "Met the mayor"]]);
  });

  test("a text that is no value yet stays, also when the person left the field", async () => {
    const view = await open();
    const box = field(view, "met_mayor");
    await view.user.clear(box);
    await view.user.type(box, "1 key");
    await view.user.tab();
    await jona(view, (world) => ({ ...world, flags: world.flags.slice(1) }));
    expect(box.isConnected).toBe(true);
    expect(box.value).toBe("1 key");
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    expect(box.value).toBe("1 key");
    expect((view.content() as WorldSettingsJson).flags).toEqual(FULL.flags);
  });

  test("an entry nobody types in goes without a question, and so does one the person deletes", async () => {
    const view = await open();
    await jona(view, (world) => ({ ...world, flags: world.flags.slice(1) }));
    expect(view.queryByDisplayValue("met_mayor")).toBeNull();
    await view.user.type(field(view, "Bridge"), "s");
    await view.user.click(view.getByRole("button", { name: "Remove Bridges" }));
    await waitFor(() => expect(view.queryByDisplayValue("bridge")).toBeNull());
    expect(view.queryByRole("button", { name: "Leave it deleted" })).toBeNull();
  });

  test("undoing the entry one types in asks nothing", async () => {
    const view = await open();
    await view.user.click(view.getByRole("button", { name: "Add a flag" }));
    const added = view.getAllByLabelText("What it means")[2] as HTMLInputElement;
    await view.user.type(added, "New");
    act(() => view.document.handle.history.undo());
    expect(added.isConnected).toBe(true);
    act(() => view.document.handle.history.undo());
    expect(added.isConnected).toBe(false);
    expect(view.document.handle.conflicts).toHaveLength(0);
  });

  test.each([
    ["de", "Jona hat das gelöscht, während du daran gearbeitet hast.", "Mit meinem Text behalten", "Gelöscht lassen"],
    ["ja", "入力中にJonaさんがここを削除しました。", "自分の文章で残す", "削除のままにする"],
  ])("the question reads in the person's language (%s)", async (language, told, keep, leave) => {
    const view = await open(language);
    await view.user.click(field(view, "Met"));
    await jona(view, (world) => ({ ...world, flags: world.flags.slice(1) }));
    expect(view.getByText(told).closest("[aria-live]")).not.toBeNull();
    expect(view.getByRole("button", { name: keep })).toBeTruthy();
    expect(view.getByRole("button", { name: leave })).toBeTruthy();
  });
});
