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

import { defineModule, defineProvidedComponent, documentType, provideComponent } from "@parison/module-sdk";
import type { ProvidedProps } from "@parison/module-sdk";
import { createFakeHost, patience, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { useEffect, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";

import { AppearanceStudio } from "./AppearanceStudio.tsx";
import type { AppearanceJson } from "./model/appearance.ts";
import { PART, RIG_ID, TOWN_RIG } from "./model/fixtures.ts";

/** The condition the stand-in condition field stores. */
const WINTER = { all: [{ test: "season", is: "winter" }] };

/**
 * A stand-in for the world module's condition field: one button that sets the winter condition.
 *
 * @param props - the field's properties
 * @returns the field
 */
function FakeCondition(props: ProvidedProps<"core.world/condition-field@1">): ReactElement {
  return (
    <div role="group" aria-label="When does this hold?">
      <button type="button" onClick={() => props.onChange(WINTER)}>
        Only in winter
      </button>
    </div>
  );
}

const world = defineModule({
  id: "core.world",
  views: [],
  slots: [defineProvidedComponent("core.world/condition-field@1")],
  contributions: [provideComponent("core.world/condition-field@1", async () => FakeCondition)],
});

const PROBE = documentType<unknown>("core.npc", "probe");

type View = Awaited<ReturnType<typeof renderView>>;

/** Stores an appearance as another person would; the probe sets the function. */
const outside: { store: (appearance: AppearanceJson) => void } = { store: () => undefined };

/**
 * The studio as a character editor mounts it: it holds the stored appearance and shows it for the test to read.
 *
 * @returns the probe view
 */
function Probe(): ReactElement {
  const [value, setValue] = useState<AppearanceJson | undefined>(undefined);
  const [shown, setShown] = useState(true);
  useEffect(() => {
    outside.store = setValue;
  }, []);
  return (
    <>
      <button type="button" onClick={() => setShown((now) => !now)}>
        Section
      </button>
      {shown ? <AppearanceStudio value={value} onChange={setValue} characterName="Mira" /> : null}
      <output aria-label="stored">{value === undefined ? "none" : JSON.stringify(value)}</output>
    </>
  );
}

/** Whether the declining probe's store turns the next change down, as a person answering "no" to a question does. */
const answer = { decline: false };

/**
 * The studio as the character editor mounts it behind its loss question: a change is stored only when the person
 * agrees, and the studio is told whether it was.
 *
 * @returns the probe view
 */
function DecliningProbe(): ReactElement {
  const [value, setValue] = useState<AppearanceJson | undefined>(undefined);
  return (
    <>
      <AppearanceStudio
        value={value}
        onChange={async (next) => {
          await Promise.resolve();
          if (answer.decline) return false;
          setValue(next);
          return true;
        }}
        characterName="Mira"
      />
      <output aria-label="stored">{value === undefined ? "none" : JSON.stringify(value)}</output>
    </>
  );
}

/**
 * Renders the studio over the town rig.
 *
 * @param probe - the probe that holds the stored appearance
 * @returns the view
 */
async function render(probe: () => ReactElement = Probe): Promise<View> {
  const host = createFakeHost({ modules: [definition, world], confirm: true, pickAsset: { asset: "sheet-1" } });
  return renderView(probe, {
    documentType: PROBE,
    content: {},
    module: definition,
    host,
    projectWork: [{ id: RIG_ID, module: "core.npc", type: "rig", name: "Town folk", content: TOWN_RIG }],
  });
}

/**
 * Reads the stored appearance.
 *
 * @param view - the view
 * @returns the stored appearance, or `undefined`
 */
function stored(view: View): AppearanceJson | undefined {
  const text = view.getByLabelText("stored").textContent ?? "none";
  return text === "none" ? undefined : (JSON.parse(text) as AppearanceJson);
}

/**
 * Reads the part a look of the stored appearance holds in a slot.
 *
 * @param view - the view
 * @param slot - the slot's key
 * @param variant - the variant's index, or `undefined` for the usual look
 * @returns the part's id, or `undefined`
 */
function partIn(view: View, slot: string, variant?: number): string | undefined {
  const appearance = stored(view);
  const look = variant === undefined ? appearance?.look : appearance?.variants[variant]?.look;
  return look !== undefined && "layered" in look ? look.layered.parts[slot]?.part.part : undefined;
}

/**
 * Chooses a part in a slot's list.
 *
 * @param view - the view
 * @param slot - the slot's name
 * @param part - the part's name
 */
async function choose(view: View, slot: string, part: string): Promise<void> {
  await view.user.click(view.getByRole("combobox", { name: slot }));
  await view.user.click(await view.findByRole("option", { name: part }));
}

afterEach(() => cleanup());

describe("the appearance studio", () => {
  test("a look is built, a locked hat survives trying other looks, and Esc drops a half-made variant only", async () => {
    const view = await render();
    await view.findByRole("heading", { name: "Mira has no look yet" });
    await view.user.click(view.getByRole("button", { name: "Build from parts" }));
    await view.findByRole("heading", { name: "How does Mira look?" });
    expect(partIn(view, "body")).toBe(PART.body);

    await choose(view, "Hair", "Long hair");
    await choose(view, "Hat", "Straw hat");
    expect(partIn(view, "hat")).toBe(PART.strawHat);
    expect(view.getByText("Straw hat draws Short hair instead of Long hair.")).toBeTruthy();
    expect(view.getByText("Drawn bottom to top: Body, Short hair, Straw hat")).toBeTruthy();
    expect(view.getAllByRole("button", { name: "Frame 1, 500 ms" }).length).toBeGreaterThan(0);

    const lock = view.getByRole("button", { name: "Keep Hat when trying another look" });
    await view.user.click(lock);
    expect(lock.getAttribute("aria-pressed")).toBe("true");
    for (let round = 0; round < 15; round++) {
      await view.user.click(view.getByRole("button", { name: "Try another look" }));
      expect(partIn(view, "hat")).toBe(PART.strawHat);
      expect(partIn(view, "body")).toBeDefined();
    }

    await view.user.click(view.getByRole("tab", { name: "Add a variant" }));
    await view.user.type(await view.findByRole("textbox", { name: "Name" }), "Winter");
    await view.user.click(await view.findByRole("button", { name: "Only in winter" }));
    await view.user.click(view.getByRole("button", { name: "Add variant" }));
    await view.findByRole("heading", { name: "How does Mira look when “Winter” applies?" });
    expect(stored(view)?.variants).toHaveLength(1);
    expect(stored(view)?.variants[0]?.when).toEqual(WINTER);
    await choose(view, "Coat", "Winter coat");
    expect(partIn(view, "coat", 0)).toBe(PART.coat);
    expect(partIn(view, "hat", 0)).toBeUndefined();

    const before = stored(view);
    await view.user.click(view.getByRole("tab", { name: "Add a variant" }));
    await view.user.type(await view.findByRole("textbox", { name: "Name" }), "Rain");
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(view.queryByRole("heading", { name: "New variant" })).toBeNull());
    expect(stored(view)).toEqual(before);
    expect(view.queryByRole("tab", { name: "Rain" })).toBeNull();
  });

  test("a variant's rank that is no number counts as unsaved and stays in its field when the page goes away", async () => {
    const view = await render();
    await view.findByRole("heading", { name: "Mira has no look yet" });
    await view.user.click(view.getByRole("button", { name: "Build from parts" }));
    await view.findByRole("heading", { name: "How does Mira look?" });
    await view.user.click(view.getByRole("tab", { name: "Add a variant" }));
    await view.user.type(await view.findByRole("textbox", { name: "Name" }), "Winter");
    await view.user.click(await view.findByRole("button", { name: "Only in winter" }));
    await view.user.click(view.getByRole("button", { name: "Add variant" }));
    await view.findByRole("heading", { name: "How does Mira look when “Winter” applies?" });
    const rank = view.getByRole("textbox", { name: "Rank" }) as HTMLInputElement;
    const before = stored(view)?.variants[0]?.precedence;
    fireEvent.change(rank, { target: { value: "high" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(rank.value).toBe("high");
    expect(stored(view)?.variants[0]?.precedence).toBe(before);
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.change(rank, { target: { value: "7" } });
    expect(stored(view)?.variants[0]?.precedence).toBe(7);
    expect(view.document.handle.saveState.status).not.toBe("pending");
  });

  test("a half-made variant and a refused rank are there after another look and another section", async () => {
    const view = await render();
    await view.findByRole("heading", { name: "Mira has no look yet" });
    await view.user.click(view.getByRole("button", { name: "Build from parts" }));
    await view.user.click(await view.findByRole("tab", { name: "Add a variant" }));
    await view.user.type(await view.findByRole("textbox", { name: "Name" }), "Winter");
    await view.user.click(await view.findByRole("button", { name: "Only in winter" }));
    await view.user.click(view.getByRole("tab", { name: "Usual look" }));
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Add a variant" }));
    expect(view.getByRole("textbox", { name: "Name" })).toHaveProperty("value", "Winter");
    const section = view.getByRole("button", { name: "Section" });
    await view.user.click(section);
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(section);
    expect(view.getByRole("textbox", { name: "Name" })).toHaveProperty("value", "Winter");
    await view.user.click(view.getByRole("button", { name: "Add variant" }));
    expect(stored(view)?.variants).toEqual([expect.objectContaining({ name: "Winter", when: WINTER })]);

    // A rank that is no number, and then someone else stores another one.
    fireEvent.change(view.getByRole("textbox", { name: "Rank" }), { target: { value: "high" } });
    await view.user.click(view.getByRole("tab", { name: "Usual look" }));
    const before = stored(view) as AppearanceJson;
    act(() => outside.store({ ...before, variants: before.variants.map((each) => ({ ...each, precedence: 4 })) }));
    await view.user.click(view.getByRole("tab", { name: "Winter" }));
    const rank = view.getByRole("textbox", { name: "Rank" });
    expect(rank).toHaveProperty("value", "high");
    fireEvent.change(rank, { target: { value: "7" } });
    expect(stored(view)?.variants[0]?.precedence).toBe(4);
    expect(view.getByRole("alert").textContent).toContain("4");
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    expect(stored(view)?.variants[0]?.precedence).toBe(7);
    // Once stored, a later change by someone else simply shows.
    const mine = stored(view) as AppearanceJson;
    act(() => outside.store({ ...mine, variants: mine.variants.map((each) => ({ ...each, precedence: 9 })) }));
    expect(view.getByRole("textbox", { name: "Rank" })).toHaveProperty("value", "9");
    expect(view.queryByRole("alert")).toBeNull();
  });

  test("the empty studio says what a rig is when the project has none", async () => {
    const host = createFakeHost({ modules: [definition, world], confirm: true });
    const view = await renderView(Probe, { documentType: PROBE, content: {}, module: definition, host });
    await view.findByText(/This project has no rig yet/);
    expect(view.getByRole("button", { name: "Build from parts" }).hasAttribute("disabled") || view.getByRole("button", { name: "Build from parts" }).getAttribute("aria-disabled") === "true").toBe(true);
  });

  test("the empty studio makes a rig when the project has none and opens it", async () => {
    const host = createFakeHost({ modules: [definition, world], confirm: true });
    const view = await renderView(Probe, { documentType: PROBE, content: {}, module: definition, host });
    view.host.setAction("core.npc.rig_create", () => ({ id: "rig-new" }));
    await view.user.click(await view.findByRole("button", { name: "Make a rig" }));
    await waitFor(() => expect(view.host.openedDocuments.map((entry) => entry.documentId)).toContain("rig-new"));
    expect(view.host.actionRuns("core.npc.rig_create")).toEqual([expect.objectContaining({ name: "Rig" })]);
    expect(view.content()).toEqual({});
  });

  test("a rig that cannot be made says why and leaves the look as it was", async () => {
    const host = createFakeHost({ modules: [definition, world], confirm: true });
    const view = await renderView(Probe, { documentType: PROBE, content: {}, module: definition, host });
    view.host.setAction("core.npc.rig_create", () => {
      throw new Error("No space left.");
    });
    await view.user.click(await view.findByRole("button", { name: "Make a rig" }));
    expect((await view.findByRole("alert")).textContent).toContain("No space left.");
    expect(view.host.openedDocuments).toEqual([]);
    expect(view.content()).toEqual({});
  });

  test("a change the person declines leaves nothing behind for the next change to carry", async () => {
    answer.decline = false;
    const view = await render(DecliningProbe);
    await view.user.click(await view.findByRole("button", { name: "Build from parts" }));
    await view.findByRole("heading", { name: "How does Mira look?" });
    await waitFor(() => expect(partIn(view, "body")).toBe(PART.body));
    const before = stored(view);
    const hat = partIn(view, "hat");

    answer.decline = true;
    await choose(view, "Hat", "Straw hat");
    await waitFor(() => expect(stored(view)).toEqual(before));

    answer.decline = false;
    await choose(view, "Coat", "Winter coat");
    await waitFor(() => expect(partIn(view, "coat")).toBe(PART.coat));
    expect(partIn(view, "hat")).toBe(hat);
    expect(hat).not.toBe(PART.strawHat);
  });

  const SEEDS = seedRange(1, 60, 3);

  test(`random clicks never lose a stored part choice, ${seedsTitle(SEEDS, 60)}`, async () => {
    const hair = { key: "hair", name: "Hair", parts: ["None", "Long hair", "Short hair"] };
    const slots = [
      hair,
      { key: "hat", name: "Hat", parts: ["None", "Straw hat", "Hood"] },
      { key: "coat", name: "Coat", parts: ["None", "Winter coat"] },
    ];
    for (const seed of SEEDS) {
      let random = seed >>> 0;
      const next = (): number => {
        random = (random + 0x6d2b79f5) >>> 0;
        let t = random;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
      };
      const view = await render();
      await view.user.click(await view.findByRole("button", { name: "Build from parts" }));
      await view.findByRole("heading", { name: "How does Mira look?" });
      const locked = new Set<string>();
      for (let step = 0; step < 18; step++) {
        const before = stored(view);
        const choices = Object.fromEntries(slots.map((slot) => [slot.key, partIn(view, slot.key)]));
        const roll = Math.floor(next() * 4);
        const slot = slots[Math.floor(next() * slots.length)] ?? hair;
        if (roll === 0) {
          await choose(view, slot.name, slot.parts[Math.floor(next() * slot.parts.length)] ?? "None");
          for (const other of slots) if (other !== slot) expect(partIn(view, other.key), `seed ${seed} step ${step}`).toBe(choices[other.key]);
        } else if (roll === 1) {
          await view.user.click(view.getByRole("button", { name: `Keep ${slot.name} when trying another look` }));
          if (locked.has(slot.key)) locked.delete(slot.key);
          else locked.add(slot.key);
          expect(stored(view), `seed ${seed} step ${step}`).toEqual(before);
        } else if (roll === 2) {
          await view.user.click(view.getByRole("button", { name: "Try another look" }));
          for (const key of locked) expect(partIn(view, key), `seed ${seed} step ${step}`).toBe(choices[key]);
          expect(partIn(view, "body")).toBeDefined();
        } else {
          await view.user.click(view.getByRole("tab", { name: "Add a variant" }));
          const name = await view.findByRole("textbox", { name: "Name" });
          fireEvent.change(name, { target: { value: "Half" } });
          if (next() < 0.5) await view.user.keyboard("{Escape}");
          else await view.user.click(view.getByRole("button", { name: "Cancel" }));
          await waitFor(() => expect(view.queryByRole("heading", { name: "New variant" })).toBeNull());
          expect(stored(view), `seed ${seed} step ${step}`).toEqual(before);
        }
      }
      cleanup();
    }
  }, patience(120_000));
});
