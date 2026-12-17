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
 * Tests of the changes of other characters that go in wherever the person is: once, without any view of the module,
 * and with two tabs.
 *
 * @packageDocumentation
 */

import { contribute, ContributionOutlet, useModuleDocument } from "@parison/module-sdk";
import type { ModuleUiDefinition } from "@parison/module-sdk";
import { PlaceScope } from "@parison/module-sdk/host";
import { createFakeHost, renderContribution, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, onTestFinished, test } from "vitest";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import type { RelationJson } from "../editor/relations/model/ties.ts";
import { TieWriters } from "../editor/relations/TieWriters.tsx";
import type * as TieWritersModule from "../editor/relations/TieWriters.tsx";
import definition from "../index.ts";
import { CHARACTER_DOCUMENT } from "../service/documents.ts";

import { PendingChanges } from "./PendingChanges.tsx";

/** The cast: one kind of relation. */
const CAST = { roles: [], expressions: [], relationTypes: [{ key: "friend", name: "Friend", inverse: "friend" }], relations: true, social: true };

/** Counts the people, so that every test starts with nothing on its way. */
let people = 0;

/**
 * Makes Tom, who states a relation with Mira.
 *
 * @param note - the relation's note
 * @returns the content
 */
function tom(note: string): CharacterJson {
  return { key: "tom", values: { relations: [{ id: "r-tom", other: { character: { document: "mira" } }, kind: "friend", note }] } };
}

/**
 * Creates the project of a new person.
 *
 * @returns the host and the person's name
 */
function project(): { readonly host: FakeHost; readonly username: string } {
  people += 1;
  const username = `roams-${String(people)}`;
  const host = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, storage: localStorage });
  host.setExtensions("core.npc/aspects@1", []);
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: CAST });
  host.server.add({ id: "tom", module: "core.npc", type: "character", name: "Tom", content: tom("old") });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: { key: "mira", values: {} } });
  return { host, username };
}

/**
 * Mounts the module's background work, as the shell does on every page.
 *
 * @param host - the host
 * @param module - the module, this one unless given
 * @returns the rendered work
 */
function background(host: FakeHost, module: ModuleUiDefinition = definition) {
  const permissions = { role: "OWNER", canEdit: true, canComment: true } as const;
  return renderContribution(module, "shell/background@1", "pending-changes", {
    host,
    render: (work) => (
      <PlaceScope value={{ project: { id: "project-1", name: "Starling" }, permissions }}>
        <ContributionOutlet contribution={work} load={work.value.load} props={{}} />
      </PlaceScope>
    ),
  });
}

/**
 * Leaves a change of Tom's note in the browser, as a page that closed over it does.
 *
 * @param username - the person
 * @param change - what differs
 * @returns the key it is kept under
 */
function left(username: string, change: Readonly<Record<string, unknown>> = {}): string {
  const key = `parison.personal.${username}/waiting/core.npc/tieWrites/project-1/00000001`;
  const write = { holder: "tom", relation: "r-tom", field: "note", value: "typed", bases: ["old"], label: "Note about Tom", status: "waiting", reason: null, theirs: null };
  localStorage.setItem(key, JSON.stringify({ ...write, ...change }));
  return key;
}

/**
 * Reads Tom's note from the server.
 *
 * @param host - the host
 * @returns the note
 */
function noteOf(host: FakeHost): string | undefined {
  return ((host.server.get("tom")?.content as CharacterJson).values?.relations as unknown as readonly RelationJson[])[0]?.note;
}

/**
 * Reads how often Tom was stored.
 *
 * @param host - the host
 * @returns his version
 */
function versionOf(host: FakeHost): number {
  return host.server.get("tom")?.summary.version ?? 0;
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

afterEach(() => cleanup());

describe("a change that waits for another character", () => {
  test("goes in from where an earlier version of the module kept it, and nobody else's does", async () => {
    const { host, username } = project();
    const now = left(username);
    const old = `parison.npc.tieWrites:${username}:project-1:00000001`;
    const others = `parison.npc.tieWrites:${username}x:project-1:00000001`;
    const text = localStorage.getItem(now) ?? "";
    localStorage.removeItem(now);
    [old, others].forEach((key) => localStorage.setItem(key, text));
    onTestFinished(() => localStorage.removeItem(others));
    await background(host);
    await waitFor(() => expect(noteOf(host)).toBe("typed"));
    expect(localStorage.getItem(old)).toBeNull();
    expect(localStorage.getItem(others)).toBe(text);
  });

  test("goes in once after the person left every view of the module", async () => {
    const { host, username } = project();
    await background(host);
    const character = definition.views.find((entry) => entry.id === "character");
    if (character === undefined) throw new Error("no character view");
    const view = await renderView(character, { content: { key: "mira", values: {} }, module: definition, host, reopen: "mira" });
    await view.user.click(view.getByRole("tab", { name: "Relations" }));
    const note = await view.findByLabelText("Note about Tom");
    const before = versionOf(host);
    const read = host.server.hold("read");
    fireEvent.change(note, { target: { value: "typed" } });
    fireEvent.blur(note);
    act(() => view.unmount());
    read();
    await waitFor(() => expect(noteOf(host)).toBe("typed"));
    await act(() => host.clock.advance(2_000));
    await waitFor(() => expect(Object.keys(localStorage).filter((key) => key.includes(`${username}/waiting/core.npc/tieWrites/`))).toEqual([]));
    expect(versionOf(host)).toBe(before + 1);
    expect(host.toasts).toEqual([]);
  });

  test("is told of once, also outside every view, while the full storage could not keep it", async () => {
    const { host, username } = project();
    await background(host);
    const character = definition.views.find((entry) => entry.id === "character");
    if (character === undefined) throw new Error("no character view");
    const view = await renderView(character, { content: { key: "mira", values: {} }, module: definition, host, reopen: "mira" });
    await view.user.click(view.getByRole("tab", { name: "Relations" }));
    const note = await view.findByLabelText("Note about Tom");
    fill(`parison.personal.${username}/waiting/core.npc/tieWrites/`);
    const read = host.server.hold("read");
    fireEvent.change(note, { target: { value: "typed" } });
    fireEvent.blur(note);
    act(() => view.unmount());
    await act(() => host.clock.advance(1_000));
    expect(Object.keys(localStorage).filter((key) => key.includes(`${username}/waiting/core.npc/tieWrites/`))).toEqual([]);
    const said = "Your browser could not keep a change of another character that is not stored yet. Leave this page open until it is stored.";
    expect(host.toasts.map((toast) => toast.message)).toEqual([said]);
    read();
    await waitFor(() => expect(noteOf(host)).toBe("typed"));
    expect(host.toasts).toHaveLength(1);
  });

  test("goes in when the browser closed over it, whatever page opens next", async () => {
    const { host, username } = project();
    const key = left(username);
    const before = versionOf(host);
    await background(host);
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(noteOf(host)).toBe("typed");
    expect(versionOf(host)).toBe(before + 1);
  });

  test("belongs to who made it: signing out asks about it, and discarding it keeps it from every later page", async () => {
    const { host, username } = project();
    const key = left(username);
    expect(host.person.waiting()).toBe(1);
    host.person.signOut();
    expect(localStorage.getItem(key)).toBeNull();
    const again = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, peer: host });
    await background(again);
    await act(() => again.clock.advance(60_000));
    expect(noteOf(host)).toBe("old");
  });

  test("goes in once with the app open in two tabs", async () => {
    const { host, username } = project();
    const key = left(username);
    const before = versionOf(host);
    // A second instance of the writers keeps a store of its own, as the module's code in another tab does.
    const source = "../editor/relations/TieWriters.tsx?second-tab";
    const { AppTieWriters } = (await import(/* @vite-ignore */ source)) as typeof TieWritersModule;
    /**
     * The second tab's work.
     *
     * @returns the writers
     */
    function Second(): ReactElement {
      return <AppTieWriters project="project-1" />;
    }
    const second = { ...definition, contributions: [contribute("shell/background@1", "pending-changes", { load: () => Promise.resolve(Second) })] };
    const other = createFakeHost({ modules: [second], confirm: () => true, user: { username }, peer: host });
    const read = host.server.hold("read");
    await background(host);
    await background(other, second);
    read();
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    for (let step = 0; step < 5; step += 1) {
      act(() => void globalThis.dispatchEvent(new Event("storage")));
      await act(() => host.clock.advance(5_000));
    }
    expect(noteOf(host)).toBe("typed");
    expect(versionOf(host)).toBe(before + 1);
    expect([...host.toasts, ...other.toasts]).toEqual([]);
    expect(localStorage.getItem(key)).toBeNull();
  });

  test("is read again by itself after the connection was lost", async () => {
    const { host, username } = project();
    const key = left(username);
    host.server.failNext("read", { problem: "network" });
    await background(host);
    await waitFor(() => expect(host.toasts.map((toast) => toast.message)).toEqual(["Not stored yet: Note about Tom. It is kept and goes in as soon as the character can be changed."]));
    expect(localStorage.getItem(key)).not.toBeNull();
    act(() => void globalThis.dispatchEvent(new Event("online")));
    await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
    expect(noteOf(host)).toBe("typed");
    expect(host.toasts).toHaveLength(1);
  });

  test("is told once when someone else changed the note, and leaves the character free for other tabs", async () => {
    const { host, username } = project();
    const key = left(username, { bases: ["older"] });
    await background(host);
    await waitFor(() => expect(host.toasts.map((toast) => toast.message)).toEqual(["Not stored: Note about Tom. It is kept; open the cast to decide."]));
    expect(noteOf(host)).toBe("old");
    expect(localStorage.getItem(key)).not.toBeNull();

    /**
     * Opens Tom.
     *
     * @returns whether he can be edited
     */
    function Tom(): ReactElement {
      const opened = useModuleDocument(CHARACTER_DOCUMENT, "tom");
      return <p>{opened.status === "ready" && opened.document.canEdit ? "Tom can be edited" : ""}</p>;
    }
    await act(() => host.clock.advance(1_000));
    const other = createFakeHost({ modules: [definition], confirm: () => true, user: { username }, peer: host });
    const probe = await renderView(Tom, { documentType: CHARACTER_DOCUMENT, content: { key: "probe" }, module: definition, host: other });
    expect(await probe.findByText("Tom can be edited")).toBeTruthy();
  });

  test("is told of once, with the character's name, when the server refuses it for good", async () => {
    const { host, username } = project();
    for (let time = 0; time < 9; time += 1) host.server.failNext("save", { problem: "rejected", message: "No" });
    const key = left(username);
    await background(host);
    await act(() => host.clock.advance(5_000));
    await waitFor(() => expect(host.toasts.map((toast) => toast.message)).toEqual(["Not stored: Note about Tom. It is kept; open the cast to decide."]));
    expect(localStorage.getItem(key)).not.toBeNull();
    expect(noteOf(host)).toBe("old");
  });

  for (const outage of [false, true]) {
    test(`stays in the browser until the character is saved, with a view and the character open${outage ? " and the connection lost" : ""}`, async () => {
      const { host, username } = project();
      /**
       * The page as the shell builds it: the background work, a view's writers and Tom in one tree.
       *
       * @returns the page
       */
      function Page(): ReactElement {
        const permissions = { role: "OWNER", canEdit: true, canComment: true } as const;
        const opened = useModuleDocument(CHARACTER_DOCUMENT, "tom");
        return (
          <>
            <PlaceScope value={{ project: { id: "project-1", name: "Starling" }, permissions }}>
              <PendingChanges />
            </PlaceScope>
            <TieWriters tell="toast" />
            <p>{opened.status === "ready" ? "Tom is open" : ""}</p>
          </>
        );
      }
      const page = await renderView(Page, { documentType: CHARACTER_DOCUMENT, content: { key: "probe" }, module: definition, host });
      await page.findByText("Tom is open");
      const before = versionOf(host);
      const save = outage ? (): void => undefined : host.server.hold("save");
      if (outage) for (let time = 0; time < 3; time += 1) host.server.failNext("save", { problem: "network" });
      const key = left(username);
      act(() => void globalThis.dispatchEvent(new Event("storage")));
      for (let second = 0; second < 2; second += 1) await act(() => host.clock.advance(400));
      expect(noteOf(host)).toBe("old");
      expect(localStorage.getItem(key)).not.toBeNull();
      act(() => save());
      for (let second = 0; second < 40; second += 1) await act(() => host.clock.advance(1_000));
      await waitFor(() => expect(localStorage.getItem(key)).toBeNull());
      expect(noteOf(host)).toBe("typed");
      expect(versionOf(host)).toBe(before + 1);
    });
  }
});
