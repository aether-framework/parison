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
 * Tests the rig editor through its screen: an edit lands, undo takes it back, a declined question keeps everything,
 * a reload shows what was stored, and problems stand next to their field.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { RigJson } from "../appearance/compose/compose.ts";
import { PART, TOWN_RIG } from "../appearance/studio/model/fixtures.ts";
import definition from "../index.ts";

/**
 * Finds the rig view of the module.
 *
 * @returns the view
 */
function rigView() {
  const view = definition.views.find((entry) => entry.id === "rig");
  if (view === undefined) throw new Error("no rig view");
  return view;
}

/**
 * Opens the town rig.
 *
 * @param answer - how questions are answered; changed by the test
 * @param host - the host to open it on, for a reload
 * @param reopen - the document to open again instead of a new one
 * @returns the view and the host
 */
async function open(answer: { value: boolean }, host?: FakeHost, reopen?: string) {
  const used = host ?? createFakeHost({ modules: [definition], confirm: () => answer.value });
  const view = await renderView(rigView(), { content: TOWN_RIG, module: definition, host: used, reopen });
  return { view, host: used };
}

/**
 * Types into a field and leaves it, the way a person commits a value.
 *
 * @param field - the field
 * @param value - the text
 */
function commit(field: HTMLElement, value: string): void {
  fireEvent.change(field, { target: { value } });
  fireEvent.blur(field);
}

afterEach(() => cleanup());

describe("the rig editor", () => {
  test("a frame size lands, a wrong one is explained at its field and changes nothing, and undo takes the edit back", async () => {
    const { view } = await open({ value: true });
    const width = await view.findByLabelText("Width in pixels");
    commit(width, "0");
    expect(await view.findByText("Use a whole number from 1 to 4096.")).toBeTruthy();
    expect(width.getAttribute("aria-invalid")).toBe("true");
    expect((view.content() as RigJson).frameWidth).toBe(4);
    commit(width, "8");
    await waitFor(() => expect((view.content() as RigJson).frameWidth).toBe(8));
    expect(view.document.handle.history.canUndo).toBe(true);
    act(() => view.document.handle.history.undo());
    await waitFor(() => expect((view.content() as RigJson).frameWidth).toBe(4));
    expect(view.content()).toEqual(TOWN_RIG);
  });

  test("a foot outside the frame is shown next to the foot", async () => {
    const { view } = await open({ value: true });
    commit(await view.findByLabelText("From the left"), "9");
    await waitFor(() => expect((view.content() as RigJson).foot.x).toBe(9));
    expect(await view.findByText("The foot lies outside the 4 × 4 frame.")).toBeTruthy();
  });

  test("removing a part asks first; declining keeps the rig whole, agreeing removes the part and only its own rule", async () => {
    const answer = { value: false };
    const { view, host } = await open(answer);
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    await view.user.click(await view.findByRole("button", { name: "Remove the part Hood" }));
    await waitFor(() => expect(host.confirmations).toHaveLength(1));
    expect(host.confirmations[0]?.description).toContain("Hood");
    expect(view.content()).toEqual(TOWN_RIG);
    answer.value = true;
    await view.user.click(view.getByRole("button", { name: "Remove the part Hood" }));
    await waitFor(() => expect((view.content() as RigJson).parts.some((part) => part.id === PART.hood)).toBe(false));
    const after = view.content() as RigJson;
    expect(after.parts).toHaveLength(TOWN_RIG.parts.length - 1);
    expect(after.rules.some((rule) => rule.parts.includes(PART.hood))).toBe(false);
    expect(after.rules.every((rule) => rule.parts.length > 0)).toBe(true);
    expect(after.rules).toHaveLength(TOWN_RIG.rules.length - 1);
  });

  test("a slot added in the editor is there after a reload, with a key made from its name", async () => {
    const answer = { value: true };
    const { view, host } = await open(answer);
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    await view.user.type(await view.findByLabelText("New slot"), "Cape");
    await view.user.click(view.getByRole("button", { name: "Add slot" }));
    await waitFor(() => expect((view.content() as RigJson).slots.map((slot) => slot.key)).toContain("cape"));
    await act(async () => {
      await view.document.handle.flush();
    });
    const id = view.documentId;
    cleanup();
    const again = await open(answer, host, id);
    await again.view.user.click(again.view.getByRole("tab", { name: "Look slots" }));
    expect(await again.view.findByDisplayValue("Cape")).toBeTruthy();
    expect((again.view.content() as RigJson).slots.find((slot) => slot.key === "cape")).toEqual({ key: "cape", name: "Cape", required: false });
  });
});

describe("pictures for the rig", () => {
  test("a sheet drawn four frames across for a rig that reads one per row is explained, and one press reads it as drawn", async () => {
    const used = createFakeHost({ modules: [definition], confirm: () => true, assets: [{ id: "a0000000-0000-4000-8000-000000000001", name: "body.png", width: 16, height: 16 }] });
    const view = await renderView(rigView(), { content: { ...TOWN_RIG, columns: 1 }, module: definition, host: used });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    expect(await view.findByText(/drawn 4 frames across and 4 down, but the rig reads 1 per row/u)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Read 4 frames per row" }));
    await waitFor(() => expect((view.content() as RigJson).columns).toBe(4));
    await waitFor(() => expect(view.queryByRole("button", { name: "Read 4 frames per row" })).toBeNull());
    expect(view.queryByText(/drawn 4 frames across/u)).toBeNull();
    act(() => view.document.handle.history.undo());
    await waitFor(() => expect((view.content() as RigJson).columns).toBe(1));
  });

  test("uploaded sheets land next to the rig, become parts named after their files, and the person is told where", async () => {
    const host = createFakeHost({ modules: [definition], confirm: () => true });
    host.server.add({ id: "rig-town", module: "core.npc", type: "rig", name: "Town rig", content: { ...TOWN_RIG, parts: [] }, folder: "f-characters", location: "Characters" });
    const view = await renderView(rigView(), { content: TOWN_RIG, module: definition, host, reopen: "rig-town" });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    const hat = await view.findByRole("group", { name: "Add pictures to Hat" });
    expect(within(hat).getByText(/Uploads go to Characters, next to this rig/u)).toBeTruthy();
    fireEvent.change(within(hat).getByLabelText("Upload sheets"), { target: { files: [new File(["x"], "straw hat.png", { type: "image/png" }), new File(["y"], "cap.png", { type: "image/png" })] } });
    await waitFor(() => expect((view.content() as RigJson).parts.filter((part) => part.slot === "hat").map((part) => part.name)).toEqual(["straw hat", "cap"]));
    expect(host.assets.uploads.map((upload) => ({ names: upload.names, folder: upload.folder }))).toEqual([{ names: ["straw hat.png", "cap.png"], folder: "f-characters" }]);
    expect(within(hat).getByRole("status").textContent).toBe("2 sheets are now in Characters, next to this rig.");
  });

  test("choosing from the project opens the picker in the rig's folder, so the person can upload anywhere from there", async () => {
    const host = createFakeHost({ modules: [definition], confirm: () => true, pickAsset: null });
    host.server.add({ id: "rig-town", module: "core.npc", type: "rig", name: "Town rig", content: TOWN_RIG, folder: "f-characters", location: "Characters" });
    const view = await renderView(rigView(), { content: TOWN_RIG, module: definition, host, reopen: "rig-town" });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    const hat = await view.findByRole("group", { name: "Add pictures to Hat" });
    await view.user.click(within(hat).getByRole("button", { name: "Choose from the project" }));
    await waitFor(() => expect(host.assets.picks).toHaveLength(1));
    expect(host.assets.picks[0]?.options.folder).toBe("f-characters");
    expect(view.content()).toEqual(TOWN_RIG);
  });

  test("a sheet dropped on a slot is taken there, not by the pane around it", async () => {
    const host = createFakeHost({ modules: [definition], confirm: () => true });
    const view = await renderView(rigView(), { content: TOWN_RIG, module: definition, host });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    const hat = await view.findByRole("group", { name: "Add pictures to Hat" });
    const file = new File(["x"], "bonnet.png", { type: "image/png" });
    const transfer = { types: ["Files"], files: [file], dropEffect: "none" };
    expect(fireEvent.dragOver(hat, { dataTransfer: transfer })).toBe(false);
    expect(within(hat).getByText("Let go to upload into the top of the project")).toBeTruthy();
    expect(fireEvent.drop(hat, { dataTransfer: transfer })).toBe(false);
    await waitFor(() => expect((view.content() as RigJson).parts.some((part) => part.slot === "hat" && part.name === "bonnet")).toBe(true));
    expect(host.assets.uploads[0]?.folder).toBeNull();
  });
});

describe("typing that is not stored yet", () => {
  test("a frame width typed and left without leaving the field is not shown as saved and is stored when the page goes away", async () => {
    const { view } = await open({ value: true });
    const width = await view.findByLabelText("Width in pixels");
    fireEvent.change(width, { target: { value: "8" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    expect((view.content() as RigJson).frameWidth).toBe(4);
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect((view.content() as RigJson).frameWidth).toBe(8);
    expect(view.document.handle.saveState.status).not.toBe("pending");
  });

  test("a frame width typed and left by switching to another tab is stored", async () => {
    const { view } = await open({ value: true });
    fireEvent.change(await view.findByLabelText("Width in pixels"), { target: { value: "8" } });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    expect((view.content() as RigJson).frameWidth).toBe(8);
  });

  test("a width that is no allowed number is not stored, stays visible with its message and keeps the page unsaved", async () => {
    const { view } = await open({ value: true });
    const width = await view.findByLabelText("Width in pixels");
    fireEvent.change(width, { target: { value: "0" } });
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(view.content()).toEqual(TOWN_RIG);
    expect((view.getByLabelText("Width in pixels") as HTMLInputElement).value).toBe("0");
    expect(view.getByText("Use a whole number from 1 to 4096.")).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
    // Switching away and back keeps the text, still unstored.
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Frame" }));
    expect((await view.findByLabelText("Width in pixels") as HTMLInputElement).value).toBe("0");
  });

  test("a slot name typed for a slot not added yet keeps the page unsaved and adds nothing when the page goes away", async () => {
    const { view } = await open({ value: true });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    await view.user.type(await view.findByLabelText("New slot"), "Cape");
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(view.content()).toEqual(TOWN_RIG);
    expect((view.getByLabelText("New slot") as HTMLInputElement).value).toBe("Cape");
  });

  test("a name typed for something new is there after another tab", async () => {
    const { view } = await open({ value: true });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    await view.user.type(await view.findByLabelText("New slot"), "Cape");
    await view.user.click(view.getByRole("tab", { name: "Frame" }));
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    expect((view.getByLabelText("New slot") as HTMLInputElement).value).toBe("Cape");
    expect(view.content()).toEqual(TOWN_RIG);
  });

  test("a width typed over one someone changed meanwhile is stored only once the person chooses it", async () => {
    const { view } = await open({ value: true });
    const width = await view.findByLabelText("Width in pixels");
    fireEvent.change(width, { target: { value: "0" } });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    act(() => void view.document.handle.change((rig) => ({ ...(rig as RigJson), frameWidth: 64 })));
    await view.user.click(view.getByRole("tab", { name: "Frame" }));
    const again = (await view.findByLabelText("Width in pixels")) as HTMLInputElement;
    expect(again.value).toBe("0");
    commit(again, "8");
    expect((view.content() as RigJson).frameWidth).toBe(64);
    expect(view.getByRole("alert").textContent).toContain("64");
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    expect((view.content() as RigJson).frameWidth).toBe(8);
  });

  test("a slot name typed over one someone changed meanwhile waits for the person's choice", async () => {
    const { view } = await open({ value: true });
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    const slot = TOWN_RIG.slots[0];
    if (slot === undefined) throw new Error("no slot");
    const named = (name: string) => (rig: unknown) => ({ ...(rig as RigJson), slots: (rig as RigJson).slots.map((each) => (each.key === slot.key ? { ...each, name } : each)) });
    fireEvent.change(view.getAllByDisplayValue(slot.name)[0] as HTMLElement, { target: { value: "Mine" } });
    act(() => void view.document.handle.change(named("Theirs")));
    await view.user.click(view.getByRole("tab", { name: "Frame" }));
    expect((view.content() as RigJson).slots[0]?.name).toBe("Theirs");
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Look slots" }));
    expect(view.getByDisplayValue("Mine")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect(view.getAllByDisplayValue("Theirs").length).toBeGreaterThan(0);
  });
});

describe("try it on", () => {
  test("shows a look as soon as the rig gets its first parts, and follows a removed part", async () => {
    const used = createFakeHost({ modules: [definition], confirm: () => true });
    const view = await renderView(rigView(), { content: { ...TOWN_RIG, parts: [] }, module: definition, host: used });
    await waitFor(() => expect(view.getByText("Add a slot with a part to see a look here.")).toBeTruthy());
    act(() => view.document.handle.change((current) => ({ ...(current as RigJson), parts: TOWN_RIG.parts })));
    await waitFor(() => expect(view.getByRole("button", { name: "Try another look" })).toBeTruthy());
    expect(view.queryByText("Add a slot with a part to see a look here.")).toBeNull();
    act(() => view.document.handle.change((current) => ({ ...(current as RigJson), parts: [] })));
    await waitFor(() => expect(view.getByText("Add a slot with a part to see a look here.")).toBeTruthy());
  });
});
