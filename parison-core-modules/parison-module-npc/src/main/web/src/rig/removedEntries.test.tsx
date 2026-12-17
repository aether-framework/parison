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
 * Tests that nothing a person types in an entry of a rig goes when someone else deletes the entry meanwhile.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { RigJson } from "../appearance/compose/compose.ts";
import { PART, TOWN_RIG } from "../appearance/studio/model/fixtures.ts";
import definition from "../index.ts";
import { removeAnimation, removeDirection, removePart, removeSlot } from "./model/rig.ts";

/** The colleague who deletes. */
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

/**
 * Opens the town rig at one of its sections.
 *
 * @param section - the section's name
 * @returns the view and a way for Jona to change the rig
 */
async function open(section: string) {
  const host = createFakeHost({ modules: [definition], confirm: () => true });
  const rig = definition.views.find((entry) => entry.id === "rig");
  if (rig === undefined) throw new Error("no rig view");
  const view = await renderView(rig, { content: TOWN_RIG, module: definition, host });
  await view.user.click(view.getByRole("tab", { name: section }));
  const jona = async (edit: (rig: RigJson) => RigJson): Promise<void> => {
    await act(async () => {
      view.host.server.edit(view.documentId, (content) => edit(content as RigJson), JONA);
      await view.document.refresh();
    });
  };
  const stored = (): RigJson => view.content() as RigJson;
  return { view, jona, stored };
}

afterEach(() => cleanup());

/** A field of an entry, how Jona deletes the entry, and how to read the field's stored value. */
const PLACES: readonly {
  readonly what: string;
  readonly section: string;
  readonly label: string;
  readonly before: string;
  readonly typed: string;
  readonly remove: (rig: RigJson) => RigJson;
  readonly read: (rig: RigJson) => unknown;
  readonly kept: unknown;
}[] = [
  { what: "a direction's name", section: "Directions and animations", label: "Name", before: "Left", typed: "Westward", remove: (r) => removeDirection(r, "left"), read: (r) => r.directions.find((each) => each.key === "left")?.name, kept: "Westward" },
  { what: "an animation's name", section: "Directions and animations", label: "Name", before: "Walk", typed: "Stroll", remove: (r) => removeAnimation(r, "walk"), read: (r) => r.animations.find((each) => each.key === "walk")?.name, kept: "Stroll" },
  { what: "an animation's frames", section: "Directions and animations", label: "Frames per direction", before: "3", typed: "12", remove: (r) => removeAnimation(r, "walk"), read: (r) => r.animations.find((each) => each.key === "walk")?.frames, kept: 12 },
  { what: "a slot's name", section: "Look slots", label: "Name", before: "Hat", typed: "Headwear", remove: (r) => removeSlot(r, "hat"), read: (r) => r.slots.find((each) => each.key === "hat")?.name, kept: "Headwear" },
  { what: "a part's name", section: "Look slots", label: "Name of the part", before: "Hood", typed: "Rain hood", remove: (r) => removePart(r, PART.hood), read: (r) => r.parts.find((each) => each.id === PART.hood)?.name, kept: "Rain hood" },
];

describe("an entry of a rig that someone else deletes", () => {
  /**
   * Finds a field by its label and value.
   *
   * @param view - the view
   * @param label - the label
   * @param value - the value it shows
   * @returns the field
   */
  const fieldOf = (view: Awaited<ReturnType<typeof open>>["view"], label: string, value: string): HTMLInputElement => {
    const field = view.getAllByLabelText(label).find((each): each is HTMLInputElement => (each as HTMLInputElement).value === value);
    if (field === undefined) throw new Error(`no ${label} with ${value}`);
    return field;
  };

  test.each(PLACES)("$what: the typing stays with the question and comes back with the entry", async (place) => {
    const { view, jona, stored } = await open(place.section);
    const field = fieldOf(view, place.label, place.before);
    await view.user.clear(field);
    await view.user.type(field, place.typed.slice(0, 1));
    await jona(place.remove);
    expect(await view.findByText(/Jona deleted this/)).toBeTruthy();
    expect(document.activeElement).toBe(field);
    await view.user.type(field, place.typed.slice(1));
    expect(field.value).toBe(place.typed);
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(place.read(stored())).toBe(place.kept));
    expect(view.queryByText(/deleted this/)).toBeNull();
  });

  test.each(PLACES)("$what: leaving the entry deleted takes nothing else", async (place) => {
    const { view, jona, stored } = await open(place.section);
    const field = fieldOf(view, place.label, place.before);
    await view.user.clear(field);
    await view.user.type(field, place.typed);
    await jona(place.remove);
    await view.user.click(await view.findByRole("button", { name: "Leave it deleted" }));
    await act(() => view.document.handle.flush());
    expect(stored()).toEqual(place.remove(TOWN_RIG));
    expect(document.activeElement?.tagName).toMatch(/^H[23]$/);
  });

  test("a part typed in comes back with its slot when the slot went with all its parts", async () => {
    const { view, jona, stored } = await open("Look slots");
    const field = fieldOf(view, "Name of the part", "Hood");
    await view.user.clear(field);
    await view.user.type(field, "Rain hood");
    await jona((rig) => removeSlot(rig, "hat"));
    expect(await view.findAllByText(/Jona deleted this/)).toHaveLength(1);
    const item = field.closest<HTMLElement>("ol > li");
    await view.user.click(within(item as HTMLElement).getByRole("button", { name: "Keep it with my text" }));
    await act(() => view.document.handle.flush());
    expect(stored().slots.some((slot) => slot.key === "hat")).toBe(true);
    expect(stored().parts.filter((part) => part.slot === "hat").map((part) => part.name)).toEqual(["Rain hood"]);
  });
});
