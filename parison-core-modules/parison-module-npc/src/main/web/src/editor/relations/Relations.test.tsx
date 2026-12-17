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
 * Tests that a change of a relation another character stores always reaches that character: after leaving the section
 * or the document, with a slow server, with several changes in a row, and that a change that cannot be made stays
 * visible with its reason.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";

import type { RelationJson } from "./model/ties.ts";

/** The cast: two kinds of relation that are each other's inverse, and one that reads the same both ways. */
const CAST = {
  roles: [],
  expressions: [],
  relationTypes: [
    { key: "parent", name: "Parent", inverse: "child" },
    { key: "child", name: "Child", inverse: "parent" },
    { key: "friend", name: "Friend", inverse: "friend" },
  ],
  relations: true,
  social: true,
};

/** Counts the people, so that every test starts with nothing on its way. */
let people = 0;

/**
 * Makes a character that states one relation with Mira.
 *
 * @param key - the character's key
 * @param kind - the relation's kind
 * @param note - the relation's note
 * @returns the content
 */
function knowsMira(key: string, kind: string, note: string): CharacterJson {
  return { key, values: { relations: [{ id: `r-${key}`, other: { character: { document: "mira" } }, kind, note }] } };
}

/**
 * Returns the view characters open in.
 *
 * @returns the view
 */
function characterView() {
  const view = definition.views.find((entry) => entry.id === "character");
  if (view === undefined) throw new Error("no character view");
  return view;
}

/**
 * Opens Mira's relations on a server that also holds Tom and Ana, who each state one with her.
 *
 * @returns the view and the host
 */
async function openMira() {
  people += 1;
  const host: FakeHost = createFakeHost({ modules: [definition], confirm: () => true, user: { username: `writer-${String(people)}` }, storage: localStorage });
  host.setExtensions("core.npc/aspects@1", []);
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: CAST });
  host.server.add({ id: "tom", module: "core.npc", type: "character", name: "Tom", content: knowsMira("tom", "friend", "old") });
  host.server.add({ id: "ana", module: "core.npc", type: "character", name: "Ana", content: knowsMira("ana", "parent", "old") });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: { key: "mira", values: {} } });
  const view = await renderView(characterView(), { content: { key: "mira", values: {} }, module: definition, host, reopen: "mira" });
  await view.user.click(view.getByRole("tab", { name: "Relations" }));
  await view.findByLabelText("Note about Tom");
  return { view, host };
}

/**
 * Reads the relation a character states from the server.
 *
 * @param host - the host
 * @param id - the character
 * @returns the relations
 */
function stated(host: FakeHost, id: string): readonly RelationJson[] {
  return ((host.server.get(id)?.content as CharacterJson).values?.relations ?? []) as unknown as readonly RelationJson[];
}

afterEach(() => cleanup());

describe("a relation another character stores", () => {
  test("keeps a note typed and left by a click on another tab", async () => {
    const { view, host } = await openMira();
    await view.user.click(view.getByLabelText("Note about Tom"));
    await view.user.type(view.getByLabelText("Note about Tom"), " friends");
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    await waitFor(() => expect(stated(host, "tom")[0]?.note).toBe("old friends"));
  });

  test("keeps a note when the whole editor goes away at once", async () => {
    const { view, host } = await openMira();
    const note = view.getByLabelText("Note about Tom");
    await view.user.click(note);
    await view.host.clock.advance(0);
    fireEvent.change(note, { target: { value: "new" } });
    act(() => view.unmount());
    await waitFor(() => expect(stated(host, "tom")[0]?.note).toBe("new"));
  });

  test.each(["ana", "tom"])("writes a note whose document opened too slowly once a character is open again: %s", async (next) => {
    const { view, host } = await openMira();
    const open = host.server.hold("read");
    const note = view.getByLabelText("Note about Tom");
    fireEvent.change(note, { target: { value: "slow" } });
    act(() => view.unmount());
    open();
    expect(stated(host, "tom")[0]?.note).toBe("old");
    await renderView(characterView(), { content: { key: next, values: {} }, module: definition, host, reopen: next });
    await waitFor(() => expect(stated(host, "tom")[0]?.note).toBe("slow"));
  });

  test("keeps two notes typed in a row while both documents are still opening", async () => {
    const { view, host } = await openMira();
    const open = host.server.hold("read");
    for (const name of ["Tom", "Ana"]) {
      const note = view.getByLabelText(`Note about ${name}`);
      fireEvent.change(note, { target: { value: `about ${name}` } });
      fireEvent.blur(note);
    }
    expect(view.getByLabelText("Note about Tom")).toHaveProperty("value", "about Tom");
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    open();
    await waitFor(() => {
      expect(stated(host, "tom")[0]?.note).toBe("about Tom");
      expect(stated(host, "ana")[0]?.note).toBe("about Ana");
    });
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"));
  });

  test("keeps a new kind and a removal when the section is left at once", async () => {
    const { view, host } = await openMira();
    const open = host.server.hold("read");
    await view.user.click(view.getByLabelText("What Tom is to Mira"));
    await view.user.click(await view.findByRole("option", { name: "Child" }));
    await view.user.click(view.getByRole("button", { name: "Remove relation with Ana" }));
    await waitFor(() => expect(view.queryByLabelText("Note about Ana")).toBeNull());
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    open();
    await waitFor(() => {
      expect(stated(host, "tom")[0]?.kind).toBe("parent");
      expect(stated(host, "ana")).toEqual([]);
    });
  });

  test("keeps the text with its reason when the other character is gone, until it is discarded", async () => {
    const { view, host } = await openMira();
    const open = host.server.hold("read");
    const note = view.getByLabelText("Note about Tom");
    fireEvent.change(note, { target: { value: "precious words" } });
    fireEvent.blur(note);
    host.server.remove("tom");
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    open();
    expect(await view.findByText("precious words")).toBeTruthy();
    expect(view.getByText(/The character no longer exists/u)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Discard" }));
    await waitFor(() => expect(view.queryByText("precious words")).toBeNull());
  });

  test("says that the server refused a change, and stores it once it is sent again", async () => {
    const { view, host } = await openMira();
    await view.user.click(view.getByLabelText("Note about Tom"));
    host.server.failNext("save", { problem: "rejected", status: 422, message: "Not valid." });
    fireEvent.change(view.getByLabelText("Note about Tom"), { target: { value: "refused" } });
    fireEvent.blur(view.getByLabelText("Note about Tom"));
    expect(await view.findByText(/The server refused this character/u)).toBeTruthy();
    expect(stated(host, "tom")[0]?.note).toBe("old");
    await view.user.click(view.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(stated(host, "tom")[0]?.note).toBe("refused"));
    await waitFor(() => expect(view.queryByText(/The server refused/u)).toBeNull());
  });

  test("shows a change another tab could not store, and forgets it once that tab discarded it", async () => {
    const { view } = await openMira();
    const key = `parison.personal.writer-${String(people)}/waiting/core.npc/tieWrites/project-1/other-tab`;
    const write = {
      holder: "gone",
      relation: "r",
      field: "note",
      value: "typed elsewhere",
      bases: [""],
      label: "Note about Gone",
      status: "stuck",
      reason: "changed",
      theirs: "x",
    };
    act(() => {
      localStorage.setItem(key, JSON.stringify(write));
      globalThis.dispatchEvent(new Event("storage"));
    });
    expect(await view.findByText("typed elsewhere")).toBeTruthy();
    act(() => {
      localStorage.removeItem(key);
      globalThis.dispatchEvent(new Event("storage"));
    });
    expect(view.queryByText("typed elsewhere")).toBeNull();
  });

  test("never writes over what someone else stored meanwhile unless the person says so", async () => {
    const { view, host } = await openMira();
    const open = host.server.hold("read");
    const note = view.getByLabelText("Note about Tom");
    fireEvent.change(note, { target: { value: "mine" } });
    fireEvent.blur(note);
    host.server.edit("tom", () => knowsMira("tom", "friend", "theirs"));
    open();
    expect(await view.findByText("mine")).toBeTruthy();
    expect(view.getByText(/theirs/u)).toBeTruthy();
    expect(stated(host, "tom")[0]?.note).toBe("theirs");
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    await waitFor(() => expect(stated(host, "tom")[0]?.note).toBe("mine"));
    expect(view.queryByRole("button", { name: "Store mine" })).toBeNull();
  });
});

describe("a note typed about a relation that is removed from the other character meanwhile", () => {
  /**
   * Types a note about Tom while Tom's document is being read, and stores another Tom before it is.
   *
   * @param tom - Tom's content by then
   * @returns the view and the host
   */
  async function typedMeanwhile(tom: CharacterJson) {
    const { view, host } = await openMira();
    const open = host.server.hold("read");
    const note = view.getByLabelText("Note about Tom");
    fireEvent.change(note, { target: { value: "mine" } });
    fireEvent.blur(note);
    host.server.edit("tom", () => tom);
    open();
    expect(await view.findByText("mine")).toBeTruthy();
    return { view, host };
  }
  const ANOTHER = { id: "r-other", other: { character: { document: "ana" } }, kind: "friend", note: "theirs" };

  test.each([
    ["the others stay", [ANOTHER], ["theirs", "mine"]],
    ["it was the only one", [], ["mine"]],
  ])("comes back with the text when the person keeps it: %s", async (_, relations, notes) => {
    const { view, host } = await typedMeanwhile({ key: "tom", values: { relations } });
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    await waitFor(() => expect(stated(host, "tom").map((relation) => relation.note)).toEqual(notes));
    expect(stated(host, "tom").at(-1)).toEqual({ id: "r-tom", other: { character: { document: "mira" } }, kind: "friend", note: "mine" });
    await waitFor(() => expect(view.queryByRole("button", { name: "Keep it with my text" })).toBeNull());
  });

  test("stays with its text when the same relation was stated anew", async () => {
    const anew = { id: "r-new", other: { character: { document: "mira" } }, kind: "friend", note: "anew" };
    const { view, host } = await typedMeanwhile({ key: "tom", values: { relations: [anew] } } as unknown as CharacterJson);
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    expect(await view.findByText(/This relation is already there/u)).toBeTruthy();
    expect(view.getByText("mine")).toBeTruthy();
    expect(stated(host, "tom").map((relation) => relation.note)).toEqual(["anew"]);
  });

  test("goes when the person discards it", async () => {
    const { view, host } = await typedMeanwhile({ key: "tom", values: { relations: [] } });
    await view.user.click(view.getByRole("button", { name: "Discard" }));
    await waitFor(() => expect(view.queryByText("mine")).toBeNull());
    expect(stated(host, "tom")).toEqual([]);
  });
});

describe("a relation someone else removes while its note is typed", () => {
  const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

  test("one the open character stores stays with the typed text until the person decided", async () => {
    const { view, host } = await openMira();
    const own = (id: string) => ({ id, other: { character: { document: "tom" } }, kind: "parent", note: "first" });
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [own("r-1"), { ...own("r-2"), other: { character: { document: "ana" } } }] } }), JONA);
    await view.document.refresh();
    const note = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === "first") as HTMLInputElement;
    await view.user.click(note);
    await view.user.type(note, " met at sea");
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: (((content as CharacterJson).values?.relations ?? []) as unknown[]).slice(1) } }), JONA);
    await view.document.refresh();
    await view.user.type(note, " in fall");
    expect(note.isConnected).toBe(true);
    expect(note.value).toBe("first met at sea in fall");
    expect(view.getByText(/Jona deleted this/)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((relation) => [relation.id, relation.note])).toEqual([["r-1", "first met at sea in fall"], ["r-2", "first"]]);
  });

  test("one Jona brings back with another note shows the typed text, and asks which note stays", async () => {
    const { view, host } = await openMira();
    const relation = (note: string) => ({ id: "r-1", other: { character: { document: "tom" } }, kind: "parent", note });
    const store = async (relations: readonly unknown[]): Promise<void> => {
      host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations } as never }), JONA);
      await view.document.refresh();
    };
    await store([relation("first")]);
    const note = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === "first") as HTMLInputElement;
    await view.user.click(note);
    await view.user.type(note, " more");
    await store([]);
    await view.user.tab();
    await store([relation("Jona's")]);
    expect(view.getByDisplayValue("first more")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((each) => each.note)).toEqual(["first more"]);
  });

  /**
   * Types into the note of a relation Mira states, then has Jona delete it and state the same relation again.
   *
   * @param twin - the note of the relation Jona states again
   * @returns the view, the host and the note field
   */
  async function typedWhileReplaced(twin: string) {
    const { view, host } = await openMira();
    const relation = (id: string, note: string) => ({ id, other: { character: { document: "tom" } }, kind: "parent", note });
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [relation("r-1", "first")] } }), JONA);
    await view.document.refresh();
    const note = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === "first") as HTMLInputElement;
    await view.user.click(note);
    await view.user.type(note, " more");
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [relation("r-3", twin)] } }), JONA);
    await view.document.refresh();
    return { view, host, note };
  }

  test("a relation deleted and stated again keeps the text typed in it, and brings no twin", async () => {
    const { view, host, note } = await typedWhileReplaced("");
    act(() => note.blur());
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((relation) => relation.note)).toEqual(["first more"]);
    expect(view.document.handle.conflicts).toHaveLength(0);
  });

  test("a relation deleted and stated again with a text of its own asks which text goes", async () => {
    const { view, host, note } = await typedWhileReplaced("theirs");
    act(() => note.blur());
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((relation) => relation.note)).toEqual(["theirs"]);
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual(["first more"]);
    act(() => view.document.handle.conflicts[0]?.keepMine());
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((relation) => relation.note)).toEqual(["first more"]);
  });

  test.each(["theirs", ""])("a reset of the slot, then the first relation stated again (note %j), keeps the text of both notes", async (twin) => {
    const { view, host } = await openMira();
    const relation = (id: string, other: string, note: string) => ({ id, other: { character: { document: other } }, kind: "parent", note });
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [relation("r-1", "tom", "first"), relation("r-2", "ana", "second")] } }), JONA);
    await view.document.refresh();
    const release = host.server.hold("save");
    const tom = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === "first") as HTMLInputElement;
    const ana = view.getAllByLabelText("Note about Ana").find((field) => (field as HTMLInputElement).value === "second") as HTMLInputElement;
    await view.user.click(tom);
    await view.user.type(tom, " more");
    await view.user.click(ana);
    await view.user.type(ana, " more");
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: {} }), JONA);
    await view.document.refresh();
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [relation("r-3", "tom", twin)] } }), JONA);
    await view.document.refresh();
    release();
    const first = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value.startsWith("first")) as HTMLInputElement;
    await view.user.click(first);
    await view.user.type(first, " again");
    act(() => first.blur());
    await act(async () => void (await view.document.handle.flush()));
    const everywhere = JSON.stringify([stated(host, "mira"), view.document.handle.conflicts.map((conflict) => conflict.mine)]);
    expect(everywhere).toContain("second more");
    expect(everywhere).toContain("first more again");
    expect(view.document.handle.conflicts.length).toBeGreaterThan(0);
  });

  test.each([
    ["nothing started", undefined],
    ["a list that lacks both", [] as string[]],
    ["a list that has both again", ["tom", "ana"]],
  ])("a reset of the slot after notes at two people (%s): leaving one deleted asks about the other", async (_name, again) => {
    const { view, host } = await openMira();
    const relation = (id: string, other: string, note: string) => ({ id, other: { character: { document: other } }, kind: "parent", note });
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [relation("r-1", "tom", "first"), relation("r-2", "ana", "second")] } }), JONA);
    await view.document.refresh();
    const release = host.server.hold("save");
    const tom = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === "first") as HTMLInputElement;
    const ana = view.getAllByLabelText("Note about Ana").find((field) => (field as HTMLInputElement).value === "second") as HTMLInputElement;
    await view.user.click(tom);
    await view.user.type(tom, " more");
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: {} }), JONA);
    await view.document.refresh();
    if (again !== undefined && again.length > 0) {
      host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: again.map((other, index) => relation(`n-${String(index)}`, other, "")) } }), JONA);
      await view.document.refresh();
    }
    await view.user.click(ana);
    await view.user.type(ana, " more");
    act(() => ana.blur());
    release();
    const leave = view.getAllByRole("button", { name: "Leave it deleted" });
    expect(leave.length).toBeGreaterThan(1);
    await view.user.click(leave[0] as HTMLElement);
    const left = view.getAllByRole("button", { name: "Leave it deleted" });
    expect(left.length).toBeGreaterThan(0);
    const typed = [...view.container.querySelectorAll("input")].map((field) => field.value);
    expect(typed.filter((value) => value.endsWith(" more")).length).toBeGreaterThan(0);
  });

  test("a reset of the whole slot leaves the typed text with the question, as a deleted relation does", async () => {
    const { view, host } = await openMira();
    const relation = { id: "r-1", other: { character: { document: "tom" } }, kind: "parent", note: "first" };
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations: [relation] } }), JONA);
    await view.document.refresh();
    const note = view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === "first") as HTMLInputElement;
    await view.user.click(note);
    await view.user.type(note, " more");
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: {} }), JONA);
    await view.document.refresh();
    expect(note.isConnected).toBe(true);
    expect(note.value).toBe("first more");
    expect(view.getByText(/Jona deleted this/)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((each) => each.note)).toEqual(["first more"]);
  });

  test("a text the person let go of with the relation is never stored over the version they took", async () => {
    const { view, host } = await openMira();
    const relation = (id: string, kind: string, note: string) => ({ id, other: { character: { document: "tom" } }, kind, note });
    const store = async (relations: readonly unknown[]): Promise<void> => {
      host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: { relations } as never }), JONA);
      await view.document.refresh();
    };
    const noteOf = (value: string) => view.getAllByLabelText("Note about Tom").find((field) => (field as HTMLInputElement).value === value) as HTMLInputElement;
    await store([relation("r-1", "parent", "first")]);
    await view.user.type(noteOf("first"), " more");
    await view.user.tab();
    host.server.edit("mira", (content) => ({ ...(content as CharacterJson), values: {} }), JONA);
    await view.document.refresh();
    await store([relation("r-2", "parent", "second")]);
    await view.user.type(noteOf("second"), " draft");
    await view.user.tab();
    await store([]);
    await store([relation("r-2", "friend", "second")]);
    await view.user.click(view.getAllByRole("button", { name: "Take Jona’s" })[0] as HTMLElement);
    await act(async () => void (await view.document.handle.flush()));
    expect(stated(host, "mira").map((each) => each.note)).toEqual(["second"]);
  });

  test("one another character stores leaves the text in the notice", async () => {
    const { view, host } = await openMira();
    const note = view.getByLabelText("Note about Tom");
    await view.user.click(note);
    await view.user.type(note, " friends");
    host.server.edit("tom", (content) => ({ ...(content as CharacterJson), values: { relations: [] } }), JONA);
    await view.document.refresh();
    await act(async () => void (await host.clock.advance(5000)));
    act(() => note.blur());
    expect(await view.findByText(/old friends/)).toBeTruthy();
  });
});
