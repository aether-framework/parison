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
 * Checks the characters' parts of the map editor in a page: the inspector section rings the place while open and
 * stops when closed, chooses who stands at a placement by name, lists who comes to a place, and the status item
 * writes a moved stop to the character's document once, or drops it when the stop changed meanwhile.
 *
 * @packageDocumentation
 */

import type { MapInfo, ObjectInspectorActions, ObjectUpdate, ObjectView } from "@parison-api/core.map";
import type { WorldClock, WorldMoment } from "@parison-api/core.world";
import { ContributionOutlet, defineModule, documentType, useModuleDocument, useModuleDocuments } from "@parison/module-sdk";
import type { ModuleUiDefinition } from "@parison/module-sdk";
import { PlaceScope } from "@parison/module-sdk/host";
import { createFakeHost, fakeService, renderContribution, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";
import { CHARACTER_DOCUMENT } from "../schedule/data.ts";
import { ALWAYS } from "../schedule/model/schedule.ts";
import type { ScheduleJson, StopJson } from "../schedule/model/schedule.ts";
import type { SimulatedDayJson } from "../schedule/model/wire.ts";

import { CharactersStatus } from "./CharactersStatus.tsx";
import { MAP_CONTRIBUTIONS } from "./contributions.ts";
import type { StopMove } from "./model/stops.ts";
import { store } from "./model/store.ts";
import { EMPTY_STATE } from "./model/store.ts";
import { PLACEMENT_KIND } from "./model/whereabouts.ts";
import { PlaceInspector } from "./PlaceInspector.tsx";

const MIRA = "019a0000-0000-7000-8000-000000000001";
const TOM = "019a0000-0000-7000-8000-000000000002";
const ELDER = "019a0000-0000-7000-8000-000000000004";
const MAP = "019a0000-0000-7000-8000-0000000000a1";
const BAKERY = "019a0000-0000-7000-8000-0000000000b1";
const WELL = "019a0000-0000-7000-8000-0000000000b2";

const STOP: StopJson = { id: "t1", at: { map: { document: MAP }, object: BAKERY }, time: { leaveAt: 480 } };
const TOM_SCHEDULE: ScheduleJson = {
  planSets: [{ id: "set", name: "Always", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "work", name: "Work", when: ALWAYS, body: { stops: [STOP] } }] }],
};

/** Tom bakes at the bakery from 6:00 to 8:00. */
const TOM_DAY: SimulatedDayJson = {
  character: TOM,
  reused: [],
  misses: [],
  spans: [{ walking: false, from: 360, until: 480, stop: "t1", place: `${MAP}#${BAKERY}`, cell: { x: 1, y: 1 }, activity: "cast#bake", late: 0, cost: 0, stretches: [] }],
};

const MAP_INFO = { id: MAP, name: "Village", orientation: "orthogonal", width: 10, height: 10, tileWidth: 16, tileHeight: 16 } as unknown as MapInfo;

const world = defineModule({ id: "core.world", views: [] });
const map = defineModule({ id: "core.map", views: [] });
const PROBE = documentType<unknown>("core.npc", "probe");

/**
 * Makes a map object.
 *
 * @param kind - its kind
 * @param id - its id
 * @param properties - its properties
 * @returns the object
 */
function object(kind: string, id: string, properties: Record<string, string> = {}): ObjectView {
  return { ref: { layerId: "objects", id }, kind, className: "", name: "", shape: "point", x: 0, y: 0, width: 0, height: 0, rotation: 0, points: [], properties } as unknown as ObjectView;
}

/** The updates the inspector asked for. */
let updates: ObjectUpdate[] = [];

/** Inspector actions that record what is asked. */
const ACTIONS = {
  setProperty: () => ({ ok: false, refusal: "unused" }),
  updateObject: (_ref: unknown, update: ObjectUpdate) => {
    updates.push(update);
    return { ok: true, value: { layerId: "objects", id: "x" } };
  },
  select: () => ({ ok: true, value: [] }),
  object: () => null,
} as unknown as ObjectInspectorActions;

/**
 * Makes a page that shows the inspector section of a place until it is closed, and the stored characters.
 *
 * @param shown - the object shown
 * @returns the page
 */
function page(shown: ObjectView): () => ReactElement {
  return function Page(): ReactElement {
    const [open, setOpen] = useState(true);
    const characters = useModuleDocuments(CHARACTER_DOCUMENT);
    const tom = characters.documents.find((each) => each.id === TOM);
    return (
      <div>
        <button type="button" onClick={() => setOpen(false)}>
          close
        </button>
        {open ? <PlaceInspector object={shown} map={MAP_INFO} actions={ACTIONS} /> : null}
        <CharactersStatus map={MAP_INFO} cell={null} />
        <pre aria-label="stored">{JSON.stringify(tom?.content ?? null)}</pre>
      </div>
    );
  };
}

/**
 * Returns a paused world clock at noon of a game day.
 *
 * @param day - the game day, counted from 0
 * @returns the clock
 */
function clockOn(day: number): WorldClock {
  const moment = { time: { day, minute: 720 }, playing: false, speed: 1, flags: {}, variables: {}, inputs: {} } as unknown as WorldMoment;
  const nothing = (): void => undefined;
  return { moment: () => moment, subscribe: () => nothing } as unknown as WorldClock;
}

/**
 * Renders a page with Tom, Mira and the elder archetype on a host of its own.
 *
 * @param shown - the object the inspector shows
 * @param day - the world clock's game day, or no world clock
 * @param simulated - the simulated days the server answers with
 * @returns the view
 */
async function render(shown: ObjectView, day?: number, simulated: SimulatedDayJson[] = [TOM_DAY]): Promise<Awaited<ReturnType<typeof renderView>>> {
  return renderOn(createFakeHost({ modules: modules(day), confirm: true }), shown, simulated);
}

/**
 * Lists the modules of the page's project.
 *
 * @param day - the world clock's game day, or no world clock
 * @returns the modules
 */
function modules(day?: number): ModuleUiDefinition[] {
  return [definition, day === undefined ? world : fakeService("core.world/clock@1", clockOn(day)), map];
}

/**
 * Renders a page with Tom, Mira and the elder archetype on a host, beside the module's background work.
 *
 * @param host - the host
 * @param shown - the object the inspector shows
 * @param simulated - the simulated days the server answers with
 * @returns the view
 */
async function renderOn(host: FakeHost, shown: ObjectView, simulated: SimulatedDayJson[] = [TOM_DAY]): Promise<Awaited<ReturnType<typeof renderView>>> {
  host.setAction("core.npc.simulate", () => ({ day: 1, from: 0, until: 1440, values: {}, characters: simulated }));
  const view = await renderView(page(shown), {
    documentType: PROBE,
    content: {},
    module: definition,
    host,
    projectWork: [
      { id: TOM, module: "core.npc", type: "character", name: "Tom", content: { key: "tom", values: { schedule: TOM_SCHEDULE } } },
      { id: MIRA, module: "core.npc", type: "character", name: "Mira", content: { key: "mira", values: {} } },
      { id: ELDER, module: "core.npc", type: "archetype", name: "Elder", content: { key: "elder", values: {} } },
      { id: "019a0000-0000-7000-8000-000000000003", module: "core.npc", type: "cast", name: "Cast", content: { activities: [{ id: "bake", key: "baking", name: "Baking" }] } },
    ],
  });
  const permissions = { role: "OWNER", canEdit: true, canComment: true } as const;
  await renderContribution(definition, "shell/background@1", "pending-changes", {
    host,
    render: (work) => (
      <PlaceScope value={{ project: { id: "project-1", name: "Starling" }, permissions }}>
        <ContributionOutlet contribution={work} load={work.value.load} props={{}} />
      </PlaceScope>
    ),
  });
  return view;
}

afterEach(() => {
  cleanup();
  updates = [];
  store.update(() => EMPTY_STATE);
});

describe("the place inspector", () => {
  test("rings the place while open, and closing the inspector clears the mark", async () => {
    const view = await render(object("core.npc:spot", BAKERY));
    await waitFor(() => expect(store.get().mark).toBe(`${MAP}#${BAKERY}`));
    fireEvent.click(view.getByRole("button", { name: "close" }));
    expect(store.get().mark).toBeNull();
  });

  test("lists who comes to the place, and when, by name", async () => {
    const view = await render(object("core.npc:spot", BAKERY));
    await view.findByText("Tom, Baking");
    expect(view.getByText("06:00 to 08:00")).toBeTruthy();
    expect(view.queryByText(TOM)).toBeNull();
  });

  test("says a stay over the whole day lasts all day, never that it ends when it starts", async () => {
    const allDay: SimulatedDayJson = { ...TOM_DAY, spans: TOM_DAY.spans.map((span) => ({ ...span, from: 300, until: 1740, activity: null })) };
    const view = await render(object("core.npc:spot", BAKERY), undefined, [allDay]);
    await view.findByText("Tom");
    expect(view.getByText("All day from 05:00")).toBeTruthy();
    expect(view.queryByText("05:00 to 05:00")).toBeNull();
  });

  test("counts the clock's days from one, as the game clock itself shows them", async () => {
    const view = await render(object("core.npc:spot", BAKERY), 0);
    expect(await view.findByText("On day 1 of the game clock")).toBeTruthy();
    expect(view.queryByText("On day 0 of the game clock")).toBeNull();
  });

  test("chooses who stands at a placement by name, setting exactly one of character and archetype", async () => {
    const view = await render(object(PLACEMENT_KIND, WELL));
    await view.findByText("Nobody yet: choose who stands here.");
    expect(view.queryByText(TOM)).toBeNull();
    fireEvent.click(view.getByLabelText("Who stands here?"));
    fireEvent.click(await view.findByRole("option", { name: /Elder/ }));
    expect(updates).toEqual([{ fields: { character: "", archetype: ELDER } }]);
  });
});

describe("the overlay", () => {
  test("is on before a person chose, so the characters show on a map without searching for them", () => {
    const overlay = MAP_CONTRIBUTIONS.find((contribution) => contribution.slot === "core.map/overlays@1");
    expect(overlay?.value).toMatchObject({ initiallyOn: true });
  });
});

describe("the status item", () => {
  test("writes a moved stop to the character once, and drops a move whose stop changed meanwhile", async () => {
    const view = await render(object("core.npc:spot", BAKERY));
    await view.findByText("Tom, Baking");
    const move = { character: TOM, plan: "work", stop: "t1", before: STOP, map: MAP, object: WELL };
    act(() => store.update((state) => ({ ...state, moves: [move] })));
    await waitFor(() => expect(store.get().moves).toEqual([]));
    const stored = JSON.parse(view.getByLabelText("stored").textContent ?? "null") as { values: { schedule: ScheduleJson } };
    const stop = stored.values.schedule.planSets[0]?.plans[0]?.body;
    expect(JSON.stringify(stop)).toContain(WELL);
    expect(JSON.stringify(stop)).not.toContain(BAKERY);

    // Grabbed where someone else had put it: the stop is no longer there, so nothing is written over.
    const elsewhere = { ...STOP, at: { map: { document: MAP }, object: "mill" } };
    act(() => store.update((state) => ({ ...state, moves: [{ ...move, before: elsewhere, object: BAKERY }] })));
    await waitFor(() => expect(store.get().moves).toEqual([]));
    const after = JSON.parse(view.getByLabelText("stored").textContent ?? "null") as { values: { schedule: ScheduleJson } };
    expect(JSON.stringify(after.values.schedule)).toContain(WELL);
  });

  /**
   * Moves Tom's bakery stop to the well, as a drop of the stop tool does.
   *
   * @returns the move
   */
  const move = (): StopMove => ({ character: TOM, plan: "work", stop: "t1", before: STOP, map: MAP, object: WELL });

  /**
   * Returns where the browser keeps a waiting move of Tom's stop.
   *
   * @param username - the person
   * @returns the key
   */
  const keyOf = (username: string): string => `parison.personal.${username}/waiting/core.npc/stopMoves/project-1/${TOM}/t1`;

  /**
   * Reads Tom's character from the server.
   *
   * @param host - the host
   * @returns its content as text
   */
  const tomOn = (host: FakeHost): string => JSON.stringify(host.server.get(TOM)?.content);

  test("keeps a moved stop in the browser from the drop until the character is saved", async () => {
    const host = createFakeHost({ modules: modules(), confirm: true, user: { username: "keeps" }, storage: localStorage });
    const view = await renderOn(host, object("core.npc:spot", BAKERY));
    await view.findByText("Tom, Baking");
    const open = host.server.hold("read");
    const save = host.server.hold("save");
    store.update((state) => ({ ...state, moves: [move()] }));
    expect(JSON.parse(localStorage.getItem(keyOf("keeps")) ?? "null")).toEqual(move());
    act(() => open());
    await act(() => host.clock.advance(1_000));
    expect(tomOn(host)).not.toContain(WELL);
    expect(localStorage.getItem(keyOf("keeps"))).not.toBeNull();
    act(() => save());
    await waitFor(() => expect(localStorage.getItem(keyOf("keeps"))).toBeNull());
    expect(tomOn(host)).toContain(WELL);
    expect(host.toasts).toEqual([]);
  });

  test("writes a moved stop an earlier page left, and says nothing when that page saved it already", async () => {
    localStorage.setItem(keyOf("earlier"), JSON.stringify(move()));
    const host = createFakeHost({ modules: modules(), confirm: true, user: { username: "earlier" }, storage: localStorage });
    await renderOn(host, object("core.npc:spot", BAKERY));
    await waitFor(() => expect(localStorage.getItem(keyOf("earlier"))).toBeNull());
    expect(tomOn(host)).toContain(WELL);

    const version = host.server.get(TOM)?.summary.version;
    act(() => {
      localStorage.setItem(keyOf("earlier"), JSON.stringify(move()));
      globalThis.dispatchEvent(new Event("storage"));
    });
    await waitFor(() => expect(localStorage.getItem(keyOf("earlier"))).toBeNull());
    expect(host.server.get(TOM)?.summary.version).toBe(version);
    expect(host.toasts).toEqual([]);
  });

  test("keeps a moved stop whose character could not be read, says so, and writes it once it can be", async () => {
    const host = createFakeHost({ modules: modules(), confirm: true, user: { username: "offline" }, storage: localStorage });
    const view = await renderOn(host, object("core.npc:spot", BAKERY));
    await view.findByText("Tom, Baking");
    host.server.failNext("read", { problem: "network" });
    act(() => store.update((state) => ({ ...state, moves: [move()] })));
    await waitFor(() => expect(host.toasts.map((toast) => toast.message)).toEqual([expect.stringMatching(/not stored yet/u)]));
    expect(localStorage.getItem(keyOf("offline"))).not.toBeNull();
    act(() => void globalThis.dispatchEvent(new Event("online")));
    await waitFor(() => expect(localStorage.getItem(keyOf("offline"))).toBeNull());
    expect(tomOn(host)).toContain(WELL);
  });

  test("leaves a moved stop waiting while another tab has the character open", async () => {
    /**
     * Keeps Tom open.
     *
     * @returns whether he is
     */
    function Other(): ReactElement {
      const tom = useModuleDocument(CHARACTER_DOCUMENT, TOM);
      return <p>{tom.status === "ready" && tom.document.canEdit ? "Tom is open" : ""}</p>;
    }
    const host = createFakeHost({ modules: modules(), confirm: true, user: { username: "tabs" }, storage: localStorage });
    const view = await renderOn(host, object("core.npc:spot", BAKERY));
    await view.findByText("Tom, Baking");
    const other = createFakeHost({ modules: modules(), confirm: true, user: { username: "tabs" }, peer: host });
    const editor = await renderView(Other, { documentType: PROBE, content: {}, module: definition, host: other });
    await editor.findByText("Tom is open");
    act(() => store.update((state) => ({ ...state, moves: [move()] })));
    await act(() => host.clock.advance(1_000));
    expect(store.get().moves).toEqual([move()]);
    expect(tomOn(host)).not.toContain(WELL);
    expect(host.toasts).toEqual([]);
    act(() => editor.unmount());
    await act(() => host.clock.advance(1_000));
    await waitFor(() => expect(localStorage.getItem(keyOf("tabs"))).toBeNull());
    expect(tomOn(host)).toContain(WELL);
  });

  test("drops a moved stop of a character the person may only read, and says so", async () => {
    const host = createFakeHost({ modules: modules(), confirm: true, role: "VIEWER", user: { username: "reads" }, storage: localStorage });
    const view = await renderOn(host, object("core.npc:spot", BAKERY));
    await view.findByText("Tom, Baking");
    act(() => store.update((state) => ({ ...state, moves: [move()] })));
    await waitFor(() => expect(store.get().moves).toEqual([]));
    expect(host.toasts.map((toast) => toast.message)).toEqual(["The stop could not move: you may only read this character"]);
    expect(localStorage.getItem(keyOf("reads"))).toBeNull();
  });
});
