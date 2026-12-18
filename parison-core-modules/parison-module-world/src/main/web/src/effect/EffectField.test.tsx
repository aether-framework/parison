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
 * Walks through the field for changes as an author uses it inside another module's editor: give a flag, a variable,
 * the weather and the time their new values, and lose nothing of what another module or a newer version stored.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { EffectJson, WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { PLAIN_CALENDAR } from "../model/time.ts";

/** A world with two flags and three variables. */
const SETTINGS: WorldSettingsJson = {
  calendar: PLAIN_CALENDAR,
  flags: [
    { id: "f1", key: "met_mayor", description: "Met the mayor", start: false },
    { id: "f2", key: "bridge", description: "The bridge is open", start: false },
  ],
  variables: [
    { id: "v1", key: "coins", description: "Coins", type: "INTEGER", start: { integer: 5 } },
    { id: "v2", key: "nickname", description: "Nickname", type: "TEXT", start: { text: "Sunny" } },
  ],
  bindings: [],
};

/** The weather, written as the server writes it. */
const WEATHER = {
  contributor: "core.glazz2d",
  data: {
    name: "weather",
    title: { text: "Weather", translations: { de: "Wetter", ja: "天気" } },
    choices: { clear: { text: "Clear", translations: {} }, rain: { text: "Rain", translations: {} } },
    initial: "clear",
  },
};

/** The embedding module's document type. */
const NPC = documentType<unknown>("acme.npc", "npc");

/** The embedding module. */
const npcModule = defineModule({ id: "acme.npc", views: [] });

/** The rendered field. */
type View = Awaited<ReturnType<typeof renderView>>;

/**
 * Creates the embedding view, which keeps the list the field hands it and shows it.
 *
 * @param initial - the stored list
 * @param readOnly - whether the list can only be read
 * @returns the view
 */
function embedder(initial: unknown, readOnly: boolean): () => ReactElement {
  return function NpcView(): ReactElement {
    const [value, setValue] = useState<unknown>(initial);
    return (
      <>
        <ProvidedOutlet slot="core.world/effect-field@1" props={{ value, onChange: setValue, readOnly }} absent={<p>No world module</p>} />
        <output aria-label="stored">{JSON.stringify(value) ?? "none"}</output>
      </>
    );
  };
}

/**
 * Renders the field inside another module's view.
 *
 * @param initial - the stored list
 * @param options - the world, the language and whether the list can only be read
 * @returns the rendered view
 */
async function renderField(
  initial: unknown = undefined,
  options: { readonly settings?: WorldSettingsJson; readonly language?: string; readonly readOnly?: boolean } = {},
): Promise<View> {
  const language = options.language ?? "en";
  const host = createFakeHost({ modules: [definition, npcModule], confirm: true, language, extensions: { "core.world/situation-inputs@1": [WEATHER] } });
  const view = await renderView(embedder(initial, options.readOnly === true), {
    documentType: NPC,
    content: {},
    module: npcModule,
    host,
    projectWork: [{ id: "world-1", module: "core.world", type: "world", name: "World", content: options.settings ?? SETTINGS }],
  });
  await view.findByRole("group", { name: language === "de" ? "Was ändert sich im Spiel?" : "What changes in the game?" });
  return view;
}

/**
 * Reads the stored list.
 *
 * @param view - the rendered view
 * @returns the stored list
 */
function stored(view: View): unknown {
  const text = view.getByLabelText("stored").textContent ?? "none";
  return text === "none" ? undefined : JSON.parse(text);
}

/**
 * Adds a change by the menu.
 *
 * @param view - the rendered view
 * @param name - the change's name in the menu
 */
async function addChange(view: View, name: string): Promise<void> {
  await view.user.click(view.getByRole("button", { name: "Add a change" }));
  await view.user.click(await view.findByRole("menuitem", { name }));
}

/**
 * Picks an entry of a select.
 *
 * @param view - the rendered view
 * @param label - the select's name
 * @param option - the entry's words
 */
async function pick(view: View, label: string, option: string): Promise<void> {
  await view.user.click(view.getByRole("combobox", { name: label }));
  await view.user.click(await view.findByRole("option", { name: option }));
}

describe("the field for changes", () => {
  afterEach(cleanup);

  test("stores a flag, a variable, the weather and the time in the form the server reads", async () => {
    const view = await renderField();
    expect(view.getByText("Nothing changes")).toBeTruthy();

    await addChange(view, "Flag");
    await pick(view, "Which flag?", "The bridge is open");
    await pick(view, "What the flag becomes", "is off");
    await addChange(view, "Variable");
    await pick(view, "How the value changes", "changes by");
    const amount = view.getByLabelText("Value");
    await view.user.clear(amount);
    await view.user.type(amount, "-3");
    await addChange(view, "Weather");
    await pick(view, "Choice", "Rain");
    await addChange(view, "Time of day");
    const time = view.getByLabelText("It becomes");
    await view.user.clear(time);
    await view.user.type(time, "19:30");

    expect(stored(view)).toEqual([
      { set: "flag", flag: { world: { document: "world-1" }, flag: "f2" }, value: false },
      { set: "variable", variable: { world: { document: "world-1" }, variable: "v1" }, change: "add", value: { integer: -3 } },
      { set: "input", input: "core.glazz2d/weather", value: "rain" },
      { set: "time", minute: 1170 },
    ]);
  });

  test("a variable of another type starts with its own value and is never added to as a text", async () => {
    const view = await renderField([{ set: "variable", variable: { world: { document: "world-1" }, variable: "v1" }, change: "add", value: { integer: 2 }, why: "kept" }]);
    await pick(view, "Which variable?", "Nickname");
    expect(stored(view)).toEqual([
      { set: "variable", variable: { world: { document: "world-1" }, variable: "v2" }, change: "set", value: { text: "Sunny" }, why: "kept" },
    ]);
    await view.user.click(view.getByRole("combobox", { name: "How the value changes" }));
    expect(await view.findAllByRole("option")).toHaveLength(1);
  });

  test("a flag the world no longer has stays chosen and marked", async () => {
    const gone = [{ set: "flag", flag: { world: { document: "world-1" }, flag: "gone" }, value: true }];
    const view = await renderField(gone);
    expect(view.getByRole("combobox", { name: "Which flag?" }).textContent).toContain("Removed from the world settings");
    expect(stored(view)).toEqual(gone);
  });

  test("a world without flags and variables offers none to change and says why", async () => {
    const view = await renderField(undefined, { settings: { ...SETTINGS, flags: [], variables: [] } });
    await view.user.click(view.getByRole("button", { name: "Add a change" }));
    const flag = await view.findByRole("menuitem", { name: /^Flag/ });
    expect(flag.getAttribute("aria-disabled")).toBe("true");
    expect(flag.textContent).toContain("No flags yet. Add them in the world settings.");
    expect(stored(view)).toBeUndefined();
  });

  test("shows what it does not know and keeps it until the person removes it", async () => {
    const strange = [
      { set: "fact", fact: { kind: "acme.shops:item", subject: "carrot", count: true }, change: "add", value: { integer: 2 } },
      { set: "romance", who: "mira" },
      { set: "time", minute: "late" },
      "not a change",
      { set: "input", input: "acme.gone/season", value: "dry" },
    ];
    const view = await renderField(strange);
    expect(view.getByText("carrot +2")).toBeTruthy();
    expect(view.getByText("romance")).toBeTruthy();
    expect(view.getAllByText(/The values stored for this change do not fit it/)).toHaveLength(2);
    expect(view.getByText("acme.gone/season")).toBeTruthy();
    expect(stored(view)).toEqual(strange);

    await view.user.click(view.getAllByRole("button", { name: "Remove this change" })[1] as HTMLElement);
    expect(stored(view)).toEqual([strange[0], strange[2], strange[3], strange[4]]);
    expect(document.activeElement).toBe(view.getByRole("button", { name: "Add a change" }));
  });

  test("a half-typed row that is removed never writes into the row that moves up", async () => {
    const time = (minute: number): EffectJson => ({ set: "time", minute });
    const view = await renderField([time(600), time(700)]);
    const first = view.getAllByLabelText("It becomes")[0] as HTMLInputElement;
    await view.user.clear(first);
    await view.user.type(first, "2");
    await view.user.click(view.getAllByRole("button", { name: "Remove this change" })[0] as HTMLElement);
    expect(stored(view)).toEqual([time(700)]);
    expect((view.getByLabelText("It becomes") as HTMLInputElement).value).toBe("11:40");
  });

  test("a value typed and not readable stays in its box and counts as unsaved", async () => {
    const view = await renderField([{ set: "time", minute: 600 }]);
    const box = view.getByLabelText("It becomes") as HTMLInputElement;
    await view.user.clear(box);
    await view.user.type(box, "25:99");
    expect(view.getByText("Type a time like 06:00.")).toBeTruthy();
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(box.value).toBe("25:99");
    expect(stored(view)).toEqual([{ set: "time", minute: 600 }]);
    expect(view.document.handle.saveState.status).toBe("pending");
  });

  test("a value that is no list is kept until the person confirms starting over", async () => {
    const view = await renderField({ every: "thing" });
    expect(view.getByText(/stored in a form this editor does not know/)).toBeTruthy();
    expect(stored(view)).toEqual({ every: "thing" });
    await view.user.click(view.getByRole("button", { name: "Start over" }));
    await waitFor(() => expect(stored(view)).toEqual([]));
  });

  test("a reader sees every change and can edit none, in the person's language", async () => {
    const view = await renderField([{ set: "input", input: "core.glazz2d/weather", value: "rain" }], { readOnly: true, language: "de" });
    expect(view.getByText("Wetter")).toBeTruthy();
    expect(view.queryByRole("button", { name: "Änderung hinzufügen" })).toBeNull();
    expect(view.queryByRole("button", { name: "Diese Änderung entfernen" })).toBeNull();
    const field = view.getByRole("group", { name: "Was ändert sich im Spiel?" });
    expect(within(field).getByRole("combobox").hasAttribute("disabled")).toBe(true);
  });

  const SEEDS = seedRange(1, 200, 6);

  // One test per seed, so each seed has its own time bound and a slow machine cannot fail the whole range.
  for (const seed of SEEDS) {
    test(`seed ${String(seed)} of ${seedsTitle(SEEDS, 200)}: random edits never drop or change another entry`, async () => {
      let state = seed >>> 0;
      const next = (bound: number): number => {
        state = (state + 0x6d2b79f5) >>> 0;
        let t = state;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return Math.floor((((t ^ (t >>> 14)) >>> 0) / 4294967296) * bound);
      };
      const odd = (id: number): unknown =>
        [
          { set: "future", id },
          { set: "fact", fact: { kind: "acme.shops:item", subject: `item ${String(id)}` }, change: "set", value: { integer: id } },
          { set: "flag", id },
          `entry ${String(id)}`,
        ][next(4)];
      // The model: what must be stored, and what each box shows; no box for an entry the field does not know.
      const model: { entry: unknown; box: string | null }[] = Array.from({ length: 4 }, (_, id) => ({ entry: odd(id), box: null }));
      const view = await renderField(model.map((each) => each.entry));
      for (let step = 0; step < 14; step++) {
        const action = next(3);
        const context = `seed ${String(seed)}, step ${String(step)}, action ${String(action)}`;
        const boxed = model.filter((each) => each.box !== null);
        if (action === 0 || boxed.length === 0) {
          await addChange(view, "Time of day");
          model.push({ entry: { set: "time", minute: 1080 }, box: "18:00" });
        } else if (action === 1) {
          const at = next(boxed.length);
          const box = view.getAllByLabelText("It becomes")[at] as HTMLInputElement;
          const row = boxed[at] as (typeof model)[number];
          const hour = 10 + next(10);
          const readable = next(2) === 0;
          const text = readable ? `${String(hour)}:15` : "7:3";
          await view.user.clear(box);
          await view.user.type(box, text);
          row.box = text;
          if (readable) {
            row.entry = { set: "time", minute: hour * 60 + 15 };
          }
        } else {
          const at = next(model.length);
          await view.user.click(view.getAllByRole("button", { name: "Remove this change" })[at] as HTMLElement);
          model.splice(at, 1);
        }
        expect(stored(view), context).toEqual(model.map((each) => each.entry));
        expect((view.queryAllByLabelText("It becomes") as HTMLInputElement[]).map((box) => box.value), context).toEqual(
          model.flatMap((each) => (each.box === null ? [] : [each.box])),
        );
      }
    }, patience(30_000));
  }
});
