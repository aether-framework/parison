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
 * Tests the cast view: characters by face and name with their role, where each is at the world clock's moment, and
 * a clear empty state.
 *
 * @packageDocumentation
 */

import type { MapSummary } from "@parison-api/core.map";
import type { StringInfo } from "@parison-api/core.translation";
import type { WorldClock, WorldMoment } from "@parison-api/core.world";
import { createFakeHost, fakeService, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";
import type { CastJson } from "../service/documents.ts";

/** The cast. */
const CAST: CastJson = {
  roles: [{ key: "baker", name: "Baker" }],
  activities: [{ id: "act-bake", key: "bake", name: "Baking" }],
  expressions: [],
};

/**
 * Makes a world clock standing at one moment.
 *
 * @param minute - the minute of the day
 * @returns the clock
 */
function clockAt(minute: number): WorldClock {
  const moment = { time: { day: 0, minute }, playing: false, speed: 1, flags: {}, variables: {}, inputs: {} } as unknown as WorldMoment;
  const nothing = (): void => undefined;
  return {
    moment: () => moment,
    subscribe: () => nothing,
    setTime: nothing,
    advance: nothing,
    setPlaying: nothing,
    setSpeed: nothing,
    setFlag: nothing,
    setVariable: nothing,
    setInput: nothing,
  } as unknown as WorldClock;
}

/** The names of the characters in Translation. */
const NAMES = new Map([
  ["n-mira", "Mira"],
  ["n-tom", "Tom"],
]);

/** Translation's strings over {@link NAMES}. */
const STRINGS = fakeService("core.translation/strings@1", {
  find: () => Promise.resolve([]),
  ofDocument: () => Promise.resolve({}),
  string: (table: string, entry: string) => {
    const source = NAMES.get(entry);
    return Promise.resolve(source === undefined ? null : ({ table, tableName: "Characters", entry, key: entry, sourceLocale: "en", source, status: {} } as StringInfo));
  },
  subscribe: () => () => undefined,
});

/** The maps. */
const MAPS = fakeService("core.map/maps@1", {
  maps: () => Promise.resolve([]),
  map: (id: string) => Promise.resolve(id === "map-town" ? ({ id, name: "Old Town" } as MapSummary) : null),
  cell: () => Promise.resolve(null),
  region: () => Promise.resolve(null),
  subscribe: () => () => undefined,
} as never);

/**
 * Makes a character's content.
 *
 * @param key - its export key
 * @param name - the entry of its name
 * @param role - its role key, if any
 * @returns the content
 */
function character(key: string, name: string, role?: string) {
  return { key, values: { name: { table: { document: "table" }, entry: name }, ...(role === undefined ? {} : { role }) } };
}

/**
 * Finds one of the module's views.
 *
 * @param id - the view's id
 * @returns the view
 */
function viewOf(id: string) {
  const view = definition.views.find((entry) => entry.id === id);
  if (view === undefined) throw new Error(`no view ${id}`);
  return view;
}

afterEach(() => cleanup());

describe("the cast view", () => {
  test("shows each character by name and role with where it is now", async () => {
    const host = createFakeHost({ modules: [definition, STRINGS, MAPS, fakeService("core.world/clock@1", clockAt(600))] });
    host.setAction("core.npc.simulate", () => ({
      day: 0,
      from: 360,
      until: 1800,
      values: {},
      characters: [
        { character: "c-mira", plan: "p", reused: [], spans: [{ walking: false, from: 500, until: 1080, stop: "s", place: "map-town#bakery", activity: "cast#act-bake" }], misses: [] },
        { character: "c-tom", noPlan: "NO_PLAN_SET", outcome: "STAY_HOME", reused: [], spans: [], misses: [] },
      ],
    }));
    const view = await renderView(viewOf("cast"), {
        content: CAST,
      module: definition,
      host,
      projectWork: [
        { id: "c-mira", module: "core.npc", type: "character", name: "mira", content: character("mira", "n-mira", "baker") },
        { id: "c-tom", module: "core.npc", type: "character", name: "tom", content: character("tom", "n-tom") },
      ],
    });
    const mira = await waitFor(() => view.getByRole("button", { name: "Open Mira" }));
    expect(within(mira).getByText("Baker")).toBeTruthy();
    await waitFor(() => expect(within(mira).getByText("Baking at Old Town")).toBeTruthy());
    const tom = view.getByRole("button", { name: "Open Tom" });
    expect(within(tom).getByText("No plan today, stays home")).toBeTruthy();
    expect(view.getByText("Day 1, 10:00")).toBeTruthy();
  });

  test("says how to start when there are no characters", async () => {
    const host = createFakeHost({ modules: [definition, STRINGS] });
    const view = await renderView(viewOf("cast"), { content: CAST, module: definition, host });
    await waitFor(() => expect(view.getByRole("heading", { name: "No characters yet" })).toBeTruthy());
    expect(view.getByText(/game clock is not there/u)).toBeTruthy();
  });
});
