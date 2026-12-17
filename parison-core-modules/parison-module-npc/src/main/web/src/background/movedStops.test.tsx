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
 * Tests of the stops moved on the map, with the app as the shell mounts it: the background work of every project
 * opened since the person signed in, the open map, and the character open beside them.
 *
 * @packageDocumentation
 */

import type { MapInfo } from "@parison-api/core.map";
import { ContributionOutlet, useModuleDocument } from "@parison/module-sdk";
import { PlaceScope } from "@parison/module-sdk/host";
import { createFakeHost, renderContribution, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, onTestFinished, test } from "vitest";

import definition from "../index.ts";
import { CharactersStatus } from "../map/CharactersStatus.tsx";
import type { StopMove } from "../map/model/stops.ts";
import { EMPTY_STATE, store } from "../map/model/store.ts";
import { StopMoveWriters } from "../map/StopMoveWriters.tsx";
import type * as StopMoveWritersModule from "../map/StopMoveWriters.tsx";
import { ALWAYS } from "../schedule/model/schedule.ts";
import type { ScheduleJson, StopJson } from "../schedule/model/schedule.ts";
import { CHARACTER_DOCUMENT } from "../service/documents.ts";

import { PendingChanges } from "./PendingChanges.tsx";

const MAP = "019a0000-0000-7000-8000-0000000000a1";
const WELL = "019a0000-0000-7000-8000-0000000000b2";
const INN = "019a0000-0000-7000-8000-0000000000c3";
const STOP: StopJson = { id: "t1", at: { map: { document: MAP }, object: "bakery" }, time: { leaveAt: 480 } };
const SCHEDULE: ScheduleJson = {
  planSets: [{ id: "set", name: "Always", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "work", name: "Work", when: ALWAYS, body: { stops: [STOP] } }] }],
};
const MAP_INFO = { id: MAP, name: "Village", orientation: "orthogonal", width: 10, height: 10, tileWidth: 16, tileHeight: 16 } as unknown as MapInfo;

/** What the person hears of a move the server does not take. */
const REFUSED = "Tom's moved stop could not be stored. Open Tom to see why.";

/** Counts the people, so that every test starts with nothing on its way. */
let people = 0;

/** A person's project: its host and where the browser keeps the move of Tom's stop. */
interface Project {
  /** The host. */
  readonly host: FakeHost;
  /** The person. */
  readonly username: string;
  /** The key of the kept move. */
  readonly key: string;
}

/**
 * Creates the project of a new person, in which Tom stops at the bakery.
 *
 * @returns the project
 */
function project(): Project {
  people += 1;
  const username = `walks-${String(people)}`;
  const host = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, storage: localStorage });
  host.setExtensions("core.npc/aspects@1", []);
  host.setAction("core.npc.simulate", () => ({ day: 1, from: 0, until: 1440, values: {}, characters: [] }));
  host.server.add({ id: "tom", module: "core.npc", type: "character", name: "Tom", content: { key: "tom", values: { schedule: SCHEDULE } } });
  return { host, username, key: `parison.personal.${username}/waiting/core.npc/stopMoves/project-1/tom/t1` };
}

/**
 * Mounts the module's background work of a project, as the shell does on every page.
 *
 * @param host - the host
 * @param id - the project's id
 * @returns the rendered work
 */
function background(host: FakeHost, id = "project-1") {
  const permissions = { role: "OWNER", canEdit: true, canComment: true } as const;
  return renderContribution(definition, "shell/background@1", "pending-changes", {
    host,
    render: (work) => (
      <PlaceScope value={{ project: { id, name: id }, permissions }}>
        <ContributionOutlet contribution={work} load={work.value.load} props={{}} />
      </PlaceScope>
    ),
  });
}

/** What the one page shows beside the background work. */
interface PageProps {
  /** Whether Tom's editor is open as well. */
  readonly tom: boolean;
  /** When the background work is there: always, never since it could not be loaded, or once its button is pressed. */
  readonly work?: "always" | "never" | "later";
}

/**
 * The page as the shell builds it: the background work and the open map in one tree, and Tom where he is open.
 *
 * @param props - what is open
 * @returns the page
 */
function Page({ tom, work = "always" }: PageProps): ReactElement {
  const [map, setMap] = useState(true);
  const [there, setThere] = useState(work === "always");
  const permissions = { role: "OWNER", canEdit: true, canComment: true } as const;
  return (
    <>
      {there ? (
        <PlaceScope value={{ project: { id: "project-1", name: "Starling" }, permissions }}>
          <PendingChanges />
        </PlaceScope>
      ) : null}
      <button type="button" onClick={() => setMap(false)}>
        Leave the map
      </button>
      {work === "later" ? (
        <button type="button" onClick={() => setThere(!there)}>
          Background work
        </button>
      ) : null}
      {map ? <CharactersStatus map={MAP_INFO} cell={null} /> : null}
      {tom ? <Tom /> : null}
    </>
  );
}

/**
 * Keeps Tom open, as his editor does.
 *
 * @returns whether he is open
 */
function Tom(): ReactElement {
  const opened = useModuleDocument(CHARACTER_DOCUMENT, "tom");
  return <p>{opened.status === "ready" ? "Tom is open" : ""}</p>;
}

/**
 * Opens the page.
 *
 * @param host - the host
 * @param tom - whether Tom's editor is open as well
 * @param work - when the background work is there
 * @returns the rendered page
 */
async function open(host: FakeHost, tom = false, work: PageProps["work"] = "always") {
  const view = await renderView(() => <Page tom={tom} work={work} />, { documentType: CHARACTER_DOCUMENT, content: { key: "probe" }, module: definition, host });
  if (tom) await view.findByText("Tom is open");
  return view;
}

/**
 * Moves Tom's stop from the bakery, where the map shows it until he is saved, as a drop of the stop tool does.
 *
 * @param object - the new place, the well unless given
 */
function drop(object = WELL): void {
  const move: StopMove = { character: "tom", plan: "work", stop: "t1", before: STOP, map: MAP, object };
  act(() => store.update((state) => ({ ...state, moves: [...state.moves, move] })));
}

/**
 * Tells whether the server has Tom at the well.
 *
 * @param host - the host
 * @returns `true` once the move is stored
 */
function atWell(host: FakeHost): boolean {
  return JSON.stringify(host.server.get("tom")?.content).includes(WELL);
}

/**
 * Lets time pass in small steps, so that every effect runs between them.
 *
 * @param host - the host
 * @param seconds - how long
 */
async function pass(host: FakeHost, seconds: number): Promise<void> {
  for (let second = 0; second < seconds; second += 1) await act(() => host.clock.advance(1_000));
}

/**
 * Lets the browser's storage take nothing more under a prefix until the test ends, as a full one does.
 *
 * @param prefix - the prefix of the keys
 */
function fill(prefix: string): void {
  const write = localStorage.setItem.bind(localStorage);
  const put = (value: Storage["setItem"]): void => void Object.defineProperty(localStorage, "setItem", { configurable: true, writable: true, value });
  onTestFinished(() => put(write));
  put((key, value) => {
    if (key.startsWith(prefix)) throw new DOMException("full", "QuotaExceededError");
    write(key, value);
  });
}

afterEach(() => {
  cleanup();
  store.update(() => EMPTY_STATE);
  localStorage.clear();
});

describe("a stop moved on the map", () => {
  test("is stored from where an earlier version of the module kept it", async () => {
    const { host, username, key } = project();
    const old = `parison.npc.stopMoves:${username}:project-1:tom/t1`;
    localStorage.setItem(old, JSON.stringify({ character: "tom", plan: "work", stop: "t1", before: STOP, map: MAP, object: WELL } satisfies StopMove));
    await open(host);
    await waitFor(() => expect(atWell(host)).toBe(true));
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(localStorage.getItem(old)).toBeNull();
  });

  test("is stored in its own project when another one was opened before it", async () => {
    const before = createFakeHost({ modules: [definition], confirm: () => true, user: { username: `walks-${String(people + 1)}` }, storage: localStorage });
    const { host, username, key } = project();
    await background(before, "project-0");
    await open(host);
    const read = host.server.hold("read");
    drop();
    expect(Object.keys(localStorage).filter((each) => each.includes(`${username}/waiting/core.npc/stopMoves/`))).toEqual([key]);
    act(() => read());
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(atWell(host)).toBe(true);
    expect([...before.toasts, ...host.toasts]).toEqual([]);
  });

  for (const tomOpen of [false, true]) {
    const beside = tomOpen ? "with the character open" : "with the character closed";

    test(`stays in the browser until the character is saved, ${beside}`, async () => {
      const { host, key } = project();
      await open(host, tomOpen);
      const before = host.server.get("tom")?.summary.version ?? 0;
      const save = host.server.hold("save");
      drop();
      await pass(host, 5);
      expect(atWell(host)).toBe(false);
      expect(localStorage.getItem(key)).not.toBeNull();
      act(() => save());
      await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
      await pass(host, 5);
      expect(atWell(host)).toBe(true);
      expect(host.server.get("tom")?.summary.version).toBe(before + 1);
      expect(host.toasts).toEqual([]);
    });

    test(`is stored once the connection is back after three failed saves, ${beside}`, async () => {
      const { host, key } = project();
      await open(host, tomOpen);
      for (let time = 0; time < 3; time += 1) host.server.failNext("save", { problem: "network" });
      drop();
      await pass(host, 1);
      expect(atWell(host)).toBe(false);
      expect(localStorage.getItem(key)).not.toBeNull();
      await pass(host, 60);
      await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
      expect(atWell(host)).toBe(true);
    });
  }

  test("is stored after the person left the map while it was being saved", async () => {
    const { host, key } = project();
    const page = await open(host);
    host.server.failNext("save", { problem: "network" });
    drop();
    await page.user.click(page.getByRole("button", { name: "Leave the map" }));
    await pass(host, 10);
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(atWell(host)).toBe(true);
  });

  test("is stored by the next page when the browser closed before the save came through", async () => {
    const { host, username, key } = project();
    await open(host);
    host.server.hold("save");
    drop();
    await pass(host, 5);
    const kept = localStorage.getItem(key);
    expect(kept).not.toBeNull();
    // The page is gone with everything in it; the server never saw the save.
    cleanup();
    store.update(() => EMPTY_STATE);
    const later = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, storage: localStorage });
    later.server.add({ id: "tom", module: "core.npc", type: "character", name: "Tom", content: { key: "tom", values: { schedule: SCHEDULE } } });
    localStorage.setItem(key, kept ?? "");
    await background(later);
    act(() => void globalThis.dispatchEvent(new Event("pageshow")));
    await pass(later, 5);
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(atWell(later)).toBe(true);
  });

  test("is stored by the open map when the background work could not be loaded", async () => {
    const { host, key } = project();
    await open(host, false, "never");
    const before = host.server.get("tom")?.summary.version ?? 0;
    const save = host.server.hold("save");
    drop();
    await pass(host, 2);
    expect(localStorage.getItem(key)).not.toBeNull();
    act(() => save());
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(atWell(host)).toBe(true);
    expect(host.server.get("tom")?.summary.version).toBe(before + 1);
    expect(host.toasts).toEqual([]);
  });

  test("is stored once, and a refusal told once, when the background work comes and goes while it is being saved", async () => {
    for (const refused of [false, true]) {
      const { host, key } = project();
      const page = await open(host, false, "later");
      const before = host.server.get("tom")?.summary.version ?? 0;
      const save = host.server.hold("save");
      if (refused) for (let time = 0; time < 9; time += 1) host.server.failNext("save", { problem: "rejected", message: "No." });
      drop();
      for (let turn = 0; turn < 3; turn += 1) {
        await pass(host, 1);
        await page.user.click(page.getByRole("button", { name: "Background work" }));
        expect(localStorage.getItem(key)).not.toBeNull();
      }
      act(() => save());
      await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
      await pass(host, 10);
      expect(atWell(host)).toBe(!refused);
      expect(host.server.get("tom")?.summary.version).toBe(refused ? before : before + 1);
      expect(host.toasts).toHaveLength(refused ? 1 : 0);
      cleanup();
    }
  });

  for (const tomOpen of [false, true]) {
    for (const back of [false, true]) {
      test(`goes to the last place when it is moved ${back ? "back" : "on"} before the first save answered, with the character ${tomOpen ? "open" : "closed"}`, async () => {
        const { host, key } = project();
        await open(host, tomOpen);
        const before = host.server.get("tom")?.summary.version ?? 0;
        const save = host.server.hold("save");
        drop();
        await pass(host, 2);
        drop(back ? "bakery" : INN);
        await pass(host, 2);
        expect(localStorage.getItem(key)).toContain(`"object":"${back ? "bakery" : INN}"`);
        act(() => save());
        await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
        await pass(host, 20);
        const stored = JSON.stringify(host.server.get("tom")?.content);
        expect(stored).toContain(back ? "bakery" : INN);
        expect(stored).not.toContain(WELL);
        expect(host.server.get("tom")?.summary.version).toBe(before + 2);
        expect(host.toasts).toEqual([]);
      });
    }
  }

  test("goes to the last place when it was grabbed during the first save and dropped after it", async () => {
    const { host, key } = project();
    await open(host);
    drop();
    await waitFor(() => expect(atWell(host)).toBe(true));
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    // Such a drop still knows the stop as it was when it was grabbed, at the bakery.
    drop(INN);
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    await pass(host, 2);
    expect(JSON.stringify(host.server.get("tom")?.content)).toContain(INN);
    expect(host.toasts).toEqual([]);
  });

  for (const shown of [false, true]) {
    for (const later of [false, true]) {
      test(`goes to the last place and keeps the time a colleague gave it during the first save, dropped ${later ? "after" : "during"} it with ${shown ? "that" : "the old"} time shown`, async () => {
        const { host, key } = project();
        await open(host);
        const save = host.server.hold("save");
        drop();
        await pass(host, 2);
        host.server.edit("tom", (content) => JSON.parse(JSON.stringify(content).replace(JSON.stringify(STOP.time), '{"leaveAt":605}')) as object);
        const again = (): void => {
          const move: StopMove = { character: "tom", plan: "work", stop: "t1", before: shown ? { ...STOP, time: { leaveAt: 605 } } : STOP, map: MAP, object: INN };
          act(() => store.update((state) => ({ ...state, moves: [...state.moves, move] })));
        };
        if (!later) again();
        act(() => save());
        if (later) {
          await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
          again();
        }
        await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
        await pass(host, 20);
        const stored = JSON.stringify(host.server.get("tom")?.content);
        expect(host.toasts).toEqual([]);
        expect(stored).toContain(INN);
        expect(stored).toContain('"leaveAt":605');
      });
    }
  }

  test("goes to the last place on the next page when the browser closed before the first save came through", async () => {
    for (const arrived of [false, true]) {
      const { host, username, key } = project();
      await open(host);
      host.server.hold("save");
      drop();
      await pass(host, 2);
      drop(INN);
      await pass(host, 1);
      const kept = localStorage.getItem(key);
      cleanup();
      store.update(() => EMPTY_STATE);
      const later = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, storage: localStorage });
      const at = arrived ? { map: { document: MAP }, object: WELL } : STOP.at;
      const schedule = JSON.parse(JSON.stringify(SCHEDULE).replace(JSON.stringify(STOP.at), JSON.stringify(at))) as ScheduleJson;
      later.server.add({ id: "tom", module: "core.npc", type: "character", name: "Tom", content: { key: "tom", values: { schedule } } });
      localStorage.setItem(key, kept ?? "");
      await background(later);
      act(() => void globalThis.dispatchEvent(new Event("pageshow")));
      await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
      expect(JSON.stringify(later.server.get("tom")?.content)).toContain(INN);
      expect(later.toasts).toEqual([]);
      cleanup();
    }
  });

  test("belongs to who made it: signing out asks about it, and the next person neither sees nor stores it", async () => {
    const { host, username, key } = project();
    const page = await open(host);
    host.server.hold("read");
    drop();
    expect(localStorage.getItem(key)).not.toBeNull();
    expect(host.person.waiting()).toBe(1);
    act(() => host.person.signOut());
    expect(localStorage.getItem(key)).toBeNull();
    expect(store.get().moves).toEqual([]);
    page.unmount();
    for (const name of [`${username}-next`, username]) {
      const next = createFakeHost({ modules: [definition], confirm: () => true, user: { username: name }, peer: host });
      const work = await background(next);
      await pass(next, 60);
      expect(store.get().moves).toEqual([]);
      expect(next.toasts).toEqual([]);
      work.unmount();
    }
    expect(atWell(host)).toBe(false);
  });

  test("is not written over a colleague's newer place, however often it was moved before", async () => {
    const { host } = project();
    await open(host);
    const read = host.server.hold("read");
    drop();
    drop(INN);
    const colleague = JSON.parse(JSON.stringify(SCHEDULE).replace("bakery", "mill")) as ScheduleJson;
    host.server.edit("tom", () => ({ key: "tom", values: { schedule: colleague } }));
    act(() => read());
    await waitFor(() => expect(host.toasts).toHaveLength(1));
    expect(JSON.stringify(host.server.get("tom")?.content)).toContain("mill");
  });

  test("is told of once, also outside the map, while the full storage could not keep it", async () => {
    const { host, username, key } = project();
    const page = await open(host);
    fill(`parison.personal.${username}/waiting/core.npc/stopMoves/`);
    for (let time = 0; time < 3; time += 1) host.server.failNext("save", { problem: "network" });
    drop();
    await page.user.click(page.getByRole("button", { name: "Leave the map" }));
    await pass(host, 1);
    expect(localStorage.getItem(key)).toBeNull();
    expect(atWell(host)).toBe(false);
    const said = "Your browser could not keep a moved stop that is not stored yet. Leave this page open until it is stored.";
    expect(host.toasts.map((toast) => toast.message)).toEqual([said]);
    await pass(host, 60);
    expect(atWell(host)).toBe(true);
    expect(host.toasts).toHaveLength(1);
  });

  test("is told of once while the full storage could not keep it, however often the background work comes and goes, and again for the next one", async () => {
    const { host, username, key } = project();
    const page = await open(host, false, "later");
    fill(`parison.personal.${username}/waiting/core.npc/stopMoves/`);
    const said = "Your browser could not keep a moved stop that is not stored yet. Leave this page open until it is stored.";
    const save = host.server.hold("save");
    drop();
    await pass(host, 1);
    for (let time = 0; time < 4; time += 1) {
      await page.user.click(page.getByRole("button", { name: "Background work" }));
      await pass(host, 1);
    }
    expect(localStorage.getItem(key)).toBeNull();
    expect(host.toasts.map((toast) => toast.message)).toEqual([said]);
    act(() => save());
    await waitFor(() => expect(store.get().moves).toEqual([]));
    await pass(host, 5);
    expect(atWell(host)).toBe(true);
    drop(INN);
    await waitFor(() => expect(host.toasts.map((toast) => toast.message)).toEqual([said, said]));
    await pass(host, 5);
    expect(JSON.stringify(host.server.get("tom")?.content)).toContain(INN);
    expect(host.toasts).toHaveLength(2);
  });

  for (const tomOpen of [false, true]) {
    test(`is told of with the character's name when the server refuses it for good, with the character ${tomOpen ? "open" : "closed"}`, async () => {
      const { host, key } = project();
      const page = await open(host, tomOpen);
      const save = host.server.hold("save");
      for (let time = 0; time < 9; time += 1) host.server.failNext("save", { problem: "rejected", message: "A stop needs a place." });
      drop();
      await pass(host, 1);
      await page.user.click(page.getByRole("button", { name: "Leave the map" }));
      act(() => save());
      await pass(host, 5);
      expect(host.toasts.map((toast) => [toast.kind, toast.message])).toEqual([["error", "Tom's moved stop could not be stored. Open Tom to try again. The server refused the changes: A stop needs a place."]]);
      expect(localStorage.getItem(key)).toBeNull();
      expect(atWell(host)).toBe(false);
      // Tom's own document keeps the move and offers it to whoever opens him next.
      const kept = host.storage;
      const texts = Array.from({ length: kept?.length ?? 0 }, (_, at) => kept?.getItem(kept.key(at) ?? "") ?? "");
      expect(texts.filter((text) => text.includes(WELL))).toHaveLength(1);
    });
  }

  test("is told of with the character's name when the server refuses that place alone", async () => {
    const { host, key } = project();
    await open(host);
    host.server.restrict("tom", (path) => path.includes("schedule"));
    drop();
    await pass(host, 5);
    expect(host.toasts.map((toast) => toast.message)).toContain(REFUSED);
    expect(localStorage.getItem(key)).toBeNull();
    expect(atWell(host)).toBe(false);
  });

  test("is told of with the character's name when the stop was changed or the character is gone", async () => {
    const { host } = project();
    await open(host);
    const moved: StopMove = { character: "tom", name: "Tom", plan: "work", stop: "t1", before: { ...STOP, time: { leaveAt: 1 } }, map: MAP, object: WELL };
    act(() => store.update((state) => ({ ...state, moves: [moved] })));
    await waitFor(() => expect(host.toasts.map((toast) => toast.message)).toEqual(["Tom's stop could not move: the stop was changed meanwhile, so it stays where it was"]));
    act(() => store.update((state) => ({ ...state, moves: [{ ...moved, character: "gone", name: "Mira" }] })));
    await waitFor(() => expect(host.toasts.map((toast) => toast.message).slice(1)).toEqual(["Mira's stop could not move: the character no longer exists, or you may no longer open it"]));
  });

  for (const closes of [false, true]) {
    test(`is stored once with the project open in two tabs${closes ? ", also when the writing one closes over it" : ""}`, async () => {
      const { host, username, key } = project();
      const other = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, peer: host });
      // A second instance of the writers keeps a queue of its own, as the module's code in another tab does.
      const source = "../map/StopMoveWriters.tsx?second-tab";
      const second = (await import(/* @vite-ignore */ source)) as typeof StopMoveWritersModule;
      expect(second.StopMoveWriters).not.toBe(StopMoveWriters);
      const first = await open(host);
      const Second = (): ReactElement => <second.StopMoveWriters project="project-1" />;
      await renderView(Second, { documentType: CHARACTER_DOCUMENT, content: { key: "probe" }, module: definition, host: other });
      const before = host.server.get("tom")?.summary.version ?? 0;
      const save = host.server.hold("save");
      drop();
      await pass(host, 1);
      // The browser tells the other tab of the kept move.
      act(() => void globalThis.dispatchEvent(new Event("storage")));
      await pass(host, 3);
      expect(localStorage.getItem(key)).not.toBeNull();
      if (closes) first.unmount();
      act(() => save());
      await pass(host, 5);
      await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
      await pass(host, 20);
      expect(atWell(host)).toBe(true);
      expect(host.server.get("tom")?.summary.version).toBe(before + 1);
      expect([...host.toasts, ...other.toasts]).toEqual([]);
    });
  }
});
