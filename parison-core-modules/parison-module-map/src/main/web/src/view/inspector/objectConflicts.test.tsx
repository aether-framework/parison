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
 * Tests of the map's held object edits against the SDK's fake host: a rename that met another person's rename of the
 * same object, a deletion that met a rename, a rename of an object someone deleted. Each is held with the person's
 * value, shown at its field and in the inspector's list, and decided there by mouse or keyboard.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { NOTE_READ_MS } from "./fieldConflicts.ts";
import { MapView } from "../MapView.tsx";

/** The door of the fixture, at 32, 32 on the layer Places. */
const DOOR = "019a0000-0000-7000-8000-0000000000d1";

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView>>;

/**
 * The map view with fake canvases.
 *
 * @returns the view
 */
function TestedMap(): ReactElement {
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <MapView />
    </StageEnvironmentContext>
  );
}

/**
 * Renders the map with the layer Places unlocked.
 *
 * @returns the view
 */
async function renderMap(): Promise<View> {
  const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const head = MAP_CONTENT.head as { readonly layers: readonly Record<string, unknown>[] };
  const content = { ...MAP_CONTENT, head: { ...head, layers: head.layers.map((layer) => (layer.id === "places" ? { ...layer, locked: false } : layer)) } } as typeof MAP_CONTENT;
  const view = await renderView(TestedMap, { documentType: MAP, content, parted: true, module: definition, host });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  return view;
}

/**
 * Selects the door with the select tool and returns the inspector's form.
 *
 * @param view - the view
 * @returns the form
 */
async function selectDoor(view: View): Promise<HTMLElement> {
  await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
  await view.host.clock.advance(0);
  const map = view.getByRole("application");
  fireEvent.keyDown(map, { key: "s" });
  fireEvent.keyDown(map, { key: "ArrowRight" });
  fireEvent.keyDown(map, { key: "Home" });
  for (let row = 20; row > 2; row--) {
    fireEvent.keyDown(map, { key: "ArrowUp" });
  }
  for (let column = 0; column < 2; column++) {
    fireEvent.keyDown(map, { key: "ArrowRight" });
  }
  fireEvent.keyDown(map, { key: "Enter" });
  await view.host.clock.advance(0);
  return view.findByRole("form", { name: "Object fields" });
}

/**
 * Types into a field and presses Enter.
 *
 * @param field - the field
 * @param text - the text
 */
async function enter(field: HTMLElement, text: string): Promise<void> {
  await act(async () => {
    fireEvent.change(field, { target: { value: text } });
    fireEvent.keyDown(field, { key: "Enter" });
  });
}

/**
 * Lets Erik, online, rename the door while the person's own edit waits for the connection, then brings the person
 * back: their edit reaches the server after his, naming the name they saw.
 *
 * @param view - the view
 * @param act - what the person does while offline
 * @param erik - what Erik sends meanwhile
 */
async function race(view: View, act: () => Promise<void>, erik: { readonly kind: string; readonly data: Record<string, unknown> }): Promise<void> {
  const peer = view.host.live.join({ displayName: "Erik" }, view.documentId);
  view.host.live.setStatus("offline");
  await act();
  await view.host.clock.advance(100);
  peer.send(erik.kind, { part: "objects", layer: "places", id: DOOR, ...erik.data } as never);
  view.host.live.setStatus("online");
  await view.host.clock.advance(100);
}

/**
 * Returns the door as the fake server stores it.
 *
 * @param view - the view
 * @returns the door, or `undefined` once deleted
 */
function storedDoor(view: View): Record<string, unknown> | undefined {
  const parts = (view.host.server.get(view.documentId)?.content as { readonly parts: Record<string, Record<string, Record<string, unknown>>> }).parts;
  for (const [key, bucket] of Object.entries(parts)) {
    if (key.startsWith("objects/places/") && bucket[DOOR] !== undefined) {
      return bucket[DOOR];
    }
  }
  return undefined;
}

/**
 * Locks or unlocks the layer Places as a colleague and lets the person's map read the change.
 *
 * @param view - the view
 * @param locked - whether Places is locked afterwards
 */
async function lockPlaces(view: View, locked: boolean): Promise<void> {
  view.host.server.editPart(view.documentId, "@head", (head) => {
    const record = head as { readonly layers: readonly Record<string, unknown>[] };
    return { ...record, layers: record.layers.map((layer) => (layer.id === "places" ? { ...layer, locked } : layer)) };
  }, { username: "ada", displayName: "Ada" });
  view.host.live.resync(view.documentId, ["@head"]);
  for (let step = 0; step < 3; step++) {
    await view.host.clock.advance(1000);
  }
}

describe("held object edits on a map", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("a rename that met another person's rename is held at the field and in the list; Keep mine stores it over his", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    const name = within(form).getByRole("textbox", { name: "Name" });
    await race(view, () => enter(name, "Front door"), { kind: "objects.update", data: { changes: { name: "Erik's door" } } });
    expect(storedDoor(view)?.name, "Erik's name stays until the person decides").toBe("Erik's door");
    const list = await view.findByRole("region", { name: "Changes waiting for your decision" });
    expect(await within(list).findByText(/^Name of Erik's door: you wrote “Front door”, but Erik changed it to “Erik's door” first\.$/)).toBeTruthy();
    await waitFor(() => expect((within(form).getByRole("textbox", { name: "Name" }) as HTMLInputElement).value).toBe("Front door"));
    expect(await within(form).findByText(/Erik changed it to “Erik's door” meanwhile/)).toBeTruthy();
    await view.user.click(within(list).getByRole("button", { name: "Keep mine" }));
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name).toBe("Front door");
    expect(view.queryByRole("region", { name: "Changes waiting for your decision" })).toBeNull();
  });

  test("Enter pressed before the note could be read keeps nothing; once it was read, Enter keeps mine", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await race(view, () => enter(within(form).getByRole("textbox", { name: "Name" }), "Front door"), { kind: "objects.update", data: { changes: { name: "Erik's door" } } });
    const name = await waitFor(() => {
      const field = within(form).getByRole("textbox", { name: "Name" }) as HTMLInputElement;
      expect(field.value).toBe("Front door");
      return field;
    });
    const sent = view.host.live.sent(view.documentId).length;
    await act(async () => {
      fireEvent.keyDown(name, { key: "Enter" });
    });
    await view.host.clock.advance(100);
    expect(view.host.live.sent(view.documentId).length, "nothing is sent for a key the note came too late for").toBe(sent);
    expect(storedDoor(view)?.name).toBe("Erik's door");
    expect(view.getByRole("region", { name: "Changes waiting for your decision" })).toBeTruthy();
    expect(form.textContent).toContain("Not decided yet: read the note first.");
    await view.host.clock.advance(NOTE_READ_MS);
    await act(async () => {
      fireEvent.keyDown(name, { key: "Enter" });
    });
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name).toBe("Front door");
  });

  test("Escape in the field takes the other value and stores nothing", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await race(view, () => enter(within(form).getByRole("textbox", { name: "Name" }), "Front door"), { kind: "objects.update", data: { changes: { name: "Erik's door" } } });
    const name = await waitFor(() => {
      const field = within(form).getByRole("textbox", { name: "Name" }) as HTMLInputElement;
      expect(field.value).toBe("Front door");
      return field;
    });
    const sent = view.host.live.sent(view.documentId).length;
    // The person reads the note before deciding.
    await view.host.clock.advance(NOTE_READ_MS);
    await act(async () => {
      fireEvent.keyDown(name, { key: "Escape" });
    });
    await view.host.clock.advance(100);
    expect(name.value).toBe("Erik's door");
    expect(view.host.live.sent(view.documentId).length).toBe(sent);
    expect(storedDoor(view)?.name).toBe("Erik's door");
    expect(view.queryByRole("region", { name: "Changes waiting for your decision" })).toBeNull();
  });

  test("a rename refused because Places was locked meanwhile is kept, said honestly, waits while locked and is stored once unlocked", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    const before = storedDoor(view)?.name;
    view.host.live.rejectNext("locked");
    await enter(within(form).getByRole("textbox", { name: "Name" }), "Front door");
    await lockPlaces(view, true);
    expect(storedDoor(view)?.name).toBe(before);
    const messages = view.host.toasts.map((toast) => toast.message);
    expect(messages.filter((message) => /wasn't saved|was not stored/u.test(message)), "nothing says the change was lost").toEqual([]);
    expect(messages.filter((message) => /^Places was locked while you changed .+, so your change isn't stored\. It's kept for you; decide it in the inspector\.$/u.test(message))).toHaveLength(1);
    const list = await view.findByRole("region", { name: "Changes waiting for your decision" });
    expect(within(list).getByText(/^Name of .+: “Front door” isn't stored, because Places was locked while you changed it\. Yours is kept here until you decide\.$/u)).toBeTruthy();
    expect(within(list).getByText("Places is locked. Unlock it to store yours.")).toBeTruthy();
    expect((within(list).getByRole("button", { name: "Store mine" }) as HTMLButtonElement).disabled, "storing would only be refused again").toBe(true);
    await lockPlaces(view, false);
    expect(within(list).queryByText("Places is locked. Unlock it to store yours.")).toBeNull();
    await view.user.click(within(list).getByRole("button", { name: "Store mine" }));
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name).toBe("Front door");
    expect(view.queryByRole("region", { name: "Changes waiting for your decision" })).toBeNull();
  });

  test("a deletion that met a rename is not carried out; Keep the object ends it, Delete anyway deletes it", async () => {
    const view = await renderMap();
    await selectDoor(view);
    await race(view, async () => {
      await view.user.click(view.getByRole("button", { name: /^Delete/ }));
    }, { kind: "objects.update", data: { changes: { name: "Erik's door" } } });
    expect(storedDoor(view)?.name, "Erik's rename survives the deletion he never saw coming").toBe("Erik's door");
    const list = await view.findByRole("region", { name: "Changes waiting for your decision" });
    expect(await within(list).findByText(/^You deleted Erik's door, but Erik changed it meanwhile/)).toBeTruthy();
    const remove = within(list).getByRole("button", { name: "Delete anyway" });
    remove.focus();
    await view.user.keyboard("{Enter}");
    await view.host.clock.advance(100);
    expect(storedDoor(view)).toBeUndefined();
  });

  test("a rename of an object someone deleted is kept and can bring the object back with it", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await race(view, () => enter(within(form).getByRole("textbox", { name: "Name" }), "Front door"), { kind: "objects.delete", data: {} });
    expect(storedDoor(view)).toBeUndefined();
    const list = await view.findByRole("region", { name: "Changes waiting for your decision" });
    expect(await within(list).findByText(/Erik deleted .* while you changed it/)).toBeTruthy();
    await view.user.click(within(list).getByRole("button", { name: "Restore with my changes" }));
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name).toBe("Front door");
  });

  test("a name I saved that another person's decision replaced is said, with an undo that puts it back", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await enter(within(form).getByRole("textbox", { name: "Name" }), "Front door");
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name).toBe("Front door");
    const erik = view.host.live.join({ displayName: "Erik" }, view.documentId);
    // Erik kept his own value over this person's, having seen it: a decision.
    erik.send("objects.update", { part: "objects", layer: "places", id: DOOR, stroke: "keep-e1", changes: { name: "Erik's door" }, base: { name: "Front door" } } as never);
    await view.host.clock.advance(100);
    const told = await waitFor(() => {
      const toast = view.host.toasts.find((each) => each.message.startsWith("Erik replaced your Name"));
      expect(toast).toBeDefined();
      return toast;
    });
    // The object is named as the person knew it, before the decision.
    expect(told?.message).toBe("Erik replaced your Name of Front door: “Front door” is now “Erik's door”.");
    expect(told?.action?.label).toBe("Undo");
    await act(async () => {
      told?.action?.run();
    });
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name).toBe("Front door");
  });

  test("the undo of a replaced name after a third change is held, not forced", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await enter(within(form).getByRole("textbox", { name: "Name" }), "Front door");
    await view.host.clock.advance(100);
    const erik = view.host.live.join({ displayName: "Erik" }, view.documentId);
    const olga = view.host.live.join({ displayName: "Olga" }, view.documentId);
    erik.send("objects.update", { part: "objects", layer: "places", id: DOOR, stroke: "keep-e1", changes: { name: "Erik's door" }, base: { name: "Front door" } } as never);
    await view.host.clock.advance(100);
    const told = await waitFor(() => {
      const toast = view.host.toasts.find((each) => each.message.startsWith("Erik replaced your Name"));
      expect(toast).toBeDefined();
      return toast;
    });
    olga.send("objects.update", { part: "objects", layer: "places", id: DOOR, stroke: "s-olga", changes: { name: "Olga's door" }, base: { name: "Erik's door" } } as never);
    await view.host.clock.advance(100);
    expect(view.host.toasts.some((each) => each.message.startsWith("Olga replaced")), "an ordinary edit is no decision").toBe(false);
    await act(async () => {
      told?.action?.run();
    });
    await view.host.clock.advance(100);
    expect(storedDoor(view)?.name, "Olga's later value stays").toBe("Olga's door");
    const list = await view.findByRole("region", { name: "Changes waiting for your decision" });
    expect(await within(list).findByText(/you wrote “Front door”, but .* changed it to “Olga's door” first/)).toBeTruthy();
  });

  test("Enter that stores a value over one that changed meanwhile is sent as a decision", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    const name = within(form).getByRole("textbox", { name: "Name" });
    fireEvent.change(name, { target: { value: "Front door" } });
    const erik = view.host.live.join({ displayName: "Erik" }, view.documentId);
    erik.send("objects.update", { part: "objects", layer: "places", id: DOOR, changes: { name: "Erik's door" } } as never);
    await view.host.clock.advance(100);
    await waitFor(() => expect(within(form).getByText(/Changed to “Erik's door” meanwhile/)).toBeTruthy());
    await view.host.clock.advance(NOTE_READ_MS);
    await act(async () => {
      fireEvent.keyDown(name, { key: "Enter" });
    });
    await view.host.clock.advance(100);
    const last = view.host.live.sent(view.documentId).filter((op) => op.kind === "objects.update").at(-1)?.data as { readonly stroke?: string; readonly base?: unknown } | undefined;
    expect(last?.stroke?.startsWith("keep-"), "tagged as a decision, so Erik is told").toBe(true);
    expect(last?.base).toEqual({ name: "Erik's door" });
    expect(storedDoor(view)?.name).toBe("Front door");
  });

  test("a held edit is still listed after the map is opened again", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await race(view, () => enter(within(form).getByRole("textbox", { name: "Name" }), "Front door"), { kind: "objects.update", data: { changes: { name: "Erik's door" } } });
    await view.findByRole("region", { name: "Changes waiting for your decision" });
    const storage = view.host.storage;
    const stored = Array.from({ length: storage?.length ?? 0 }, (_, index) => storage?.key(index) ?? "").filter((key) => key.startsWith("parison.live.held.v1:"));
    expect(stored.length, "the held edit is in the browser's storage").toBe(1);
    expect(storage?.getItem(stored[0] as string)).toContain("Front door");
  });
});
