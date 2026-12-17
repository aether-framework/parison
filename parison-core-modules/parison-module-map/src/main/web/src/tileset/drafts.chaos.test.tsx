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
 * Named sequences of the tileset editor's draft tests: typing while the list changes under the field, a conflict that
 * locks its own element only, and the arrow keys at a conflict. The rules they check are described with the scenarios
 * in `drafts.chaos.test-support.tsx`.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { TILESET } from "../documents.ts";
import definition from "../index.ts";
import { SHEET } from "../view/fixture.test-support.ts";
import { ANIMATION, choose, COLLISION, CONTENT, PROBABILITY, PROPERTY, sound } from "./drafts.chaos.test-support.tsx";
import type { Raw } from "./edits.ts";
import { TilesetView } from "./TilesetView.tsx";

describe("typing while the list changes under the field", () => {
  afterEach(cleanup);

  test("text typed for a collision shape stays with that shape when another person removes an earlier one", async () => {
    await sound(COLLISION, ["theyRemoveEarlier", "type", "read"]);
  });

  test("text typed for a collision shape another person removes ends with a notice, not in the next shape's field", async () => {
    await sound(COLLISION, ["type", "theyRemove", "read"]);
  });

  test("a collision field that goes away with typed text never stores the shapes another person removed", async () => {
    await sound(COLLISION, ["type", "theyRemove", "theyRemoveEarlier", "save"]);
  });

  test("a frame field that goes away with typed text never stores the frame another person removed", async () => {
    await sound(ANIMATION, ["type", "theyRemove", "save"]);
  });

  test("a frame field that goes away with typed text never stores an earlier frame another person removed", async () => {
    await sound(ANIMATION, ["theyRemoveEarlier", "type", "read"]);
  });

  test("a property field that goes away with typed text never stores the property another person removed", async () => {
    await sound(PROPERTY, ["type", "theyRemove", "save"]);
  });
});

describe("a conflict locks its own element, not the list", () => {
  afterEach(cleanup);

  test("another shape of the tile is changed and saved while one shape has an open conflict", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host });
    await view.host.clock.advance(0);
    act(() => void view.document.handle.change((content) => COLLISION.seed(content as Raw)));
    await act(() => view.document.handle.flush());
    choose(view, 3);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const x = (number: number): HTMLInputElement => within(details).getByLabelText(`Rectangle ${String(number)}: X`);
    // The person changes shape 2 while another person saves another X for it: a conflict about shape 2.
    fireEvent.change(x(2), { target: { value: "77" } });
    fireEvent.keyDown(x(2), { key: "Enter" });
    view.host.server.edit(view.documentId, (content) => COLLISION.set(content, 2, 99));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.document.handle.conflicts.map((conflict) => COLLISION.conflictAt(conflict, 2))).toEqual(["exact"]);
    // Shapes 1 and 3 are not part of it.
    fireEvent.change(x(3), { target: { value: "55" } });
    fireEvent.keyDown(x(3), { key: "Enter" });
    fireEvent.change(x(1), { target: { value: "11" } });
    fireEvent.blur(x(1));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.host.toasts.map((toast) => toast.message), "nothing was refused").toEqual([]);
    expect(COLLISION.elements(view.host.server.get(view.documentId)?.content), "the server has both changes and the other person's value").toEqual([
      { element: 1, value: 11 },
      { element: 2, value: 99 },
      { element: 3, value: 55 },
    ]);
    expect(view.document.handle.conflicts.length, "the conflict of shape 2 still waits").toBe(1);
    expect(x(2).value, "the field of shape 2 still shows the person's value").toBe("77");
    // A new shape can be added too, and gets a number of its own.
    await view.user.click(within(details).getByRole("button", { name: "Cover the whole tile" }));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(COLLISION.elements(view.host.server.get(view.documentId)?.content).map((entry) => entry.element)).toEqual([1, 2, 3, 4]);
    expect(view.document.handle.conflicts.length).toBe(1);
  });

  test("a value typed in a shape another person removed, against the person's own unsaved change, waits for the decision", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host });
    await view.host.clock.advance(0);
    act(() => void view.document.handle.change((content) => COLLISION.seed(content as Raw)));
    await act(() => view.document.handle.flush());
    choose(view, 3);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const x = (): HTMLInputElement => within(details).getByLabelText("Rectangle 2: X");
    fireEvent.change(x(), { target: { value: "77" } });
    fireEvent.keyDown(x(), { key: "Enter" });
    const remove = COLLISION.remove;
    view.host.server.edit(view.documentId, (content) => (remove === null ? (content as Raw) : remove(content, 2)));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.document.handle.conflicts.length, "they removed the shape the person changed").toBe(1);
    // The person's version still shows the shape where the person had it, between the stored ones (as the second
    // rectangle; the third is the stored shape 3); a value typed in it cannot be stored before the decision.
    const held = (): HTMLInputElement => within(details).getByLabelText("Rectangle 2: X");
    expect(held().value, "the person's own value of the removed shape").toBe("77");
    fireEvent.change(held(), { target: { value: "78" } });
    fireEvent.keyDown(held(), { key: "Enter" });
    expect(held().value, "the typed text stays in the field").toBe("78");
    expect(COLLISION.elements(view.document.handle.content), "no other shape took the value").toEqual([
      { element: 1, value: 10 },
      { element: 3, value: 30 },
    ]);
    expect(details.querySelector("[data-problem]")?.textContent).toContain("Not stored yet: this belongs to an open conflict.");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(COLLISION.elements(view.host.server.get(view.documentId)?.content).map((entry) => entry.element), "the removed shape is not stored again").toEqual([1, 3]);
  });
});

describe("the arrow keys in a field at a conflict", () => {
  afterEach(cleanup);

  test("never decide the conflict of a collision shape's X", async () => {
    await sound(COLLISION, ["type", "enter", "theySame", "save", "down"]);
  });

  test("never decide the conflict of a tile's probability", async () => {
    await sound(PROBABILITY, ["type", "blur", "theySame", "read", "up"]);
  });
});
