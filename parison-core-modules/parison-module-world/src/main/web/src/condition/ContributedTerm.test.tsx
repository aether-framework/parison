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
 * Walks through the tests other modules contribute, as the server describes them: add each one, give it its values,
 * and remove it again; and a stored test whose values do not fit, or whose module is gone, stays visible and
 * removable instead of taking the whole editor with it.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { PLAIN_CALENDAR } from "../model/time.ts";

/** The id of the project's world document. */
const WORLD_ID = "world-1";

/** A plain world. */
const SETTINGS: WorldSettingsJson = { calendar: PLAIN_CALENDAR, flags: [], variables: [], bindings: [] };

/** The embedding module's document type. */
const NPC = documentType<unknown>("acme.npc", "npc");

/** The embedding module. */
const npcModule = defineModule({ id: "acme.npc", views: [] });

/**
 * The tests contributed modules describe, written exactly as the server writes them: attributes at their default are
 * left out, so a schema has no `presets` and a type has only the parts its kind uses.
 */
const DESCRIBED = [
  {
    contributor: "core.glazz2d",
    data: {
      name: "weather",
      title: { text: "Weather", translations: { de: "Wetter", ja: "天気" } },
      parameters: {
        fields: [
          {
            id: "weathers",
            label: { text: "Weathers", translations: { de: "Wetterlagen", ja: "天気" } },
            type: { kind: "flags", options: ["clear", "overcast", "rain", "snow"] },
            mandatory: true,
          },
        ],
      },
    },
  },
  {
    contributor: "acme.shops",
    data: {
      name: "open",
      title: { text: "The shop is open", translations: {} },
      parameters: {
        fields: [
          { id: "shop", label: { text: "Shop", translations: {} }, type: { kind: "text" }, mandatory: true },
          { id: "late", label: { text: "Open late", translations: {} }, type: { kind: "bool" }, defaultValue: true },
        ],
      },
    },
  },
  {
    contributor: "acme.broken",
    data: { name: "odd", title: { text: "An odd test", translations: {} }, parameters: { fields: "not a list" } },
  },
];

/**
 * Creates the embedding view, which keeps the condition the field hands it and shows it.
 *
 * @param initial - the stored condition
 * @returns the view
 */
function embedder(initial: unknown): () => ReactElement {
  return function NpcView(): ReactElement {
    const [value, setValue] = useState<unknown>(initial);
    return (
      <>
        <ProvidedOutlet slot="core.world/condition-field@1" props={{ value, onChange: setValue, subjects: ["this"] }} absent={<p>No world module</p>} />
        <output aria-label="stored">{JSON.stringify(value) ?? "none"}</output>
      </>
    );
  };
}

/**
 * Renders the field with the described tests.
 *
 * @param initial - the stored condition
 * @returns the rendered view
 */
async function renderField(initial: unknown = undefined): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({ modules: [definition, npcModule], confirm: true, extensions: { "core.world/condition-terms@1": DESCRIBED } });
  host.setAction("core.world.evaluate", () => ({ explanation: { truth: "UNKNOWN", reason: { text: "Cannot tell", translations: {} }, parts: [] } }));
  const view = await renderView(embedder(initial), {
    documentType: NPC,
    content: {},
    module: npcModule,
    host,
    projectWork: [{ id: WORLD_ID, module: "core.world", type: "world", name: "World", content: SETTINGS }],
  });
  await view.findByRole("group", { name: "When does this hold?" });
  return view;
}

/**
 * Reads the stored condition.
 *
 * @param view - the rendered view
 * @returns the stored condition
 */
function stored(view: Awaited<ReturnType<typeof renderView>>): { all: { term: string; params?: Record<string, unknown> }[] } {
  return JSON.parse(view.getByLabelText("stored").textContent ?? "null") as { all: { term: string; params?: Record<string, unknown> }[] };
}

/**
 * Adds a test by the picker.
 *
 * @param view - the rendered view
 * @param name - the test's name in the picker
 */
async function addTest(view: Awaited<ReturnType<typeof renderView>>, name: string): Promise<void> {
  await view.user.click(view.getByRole("button", { name: "Add a test" }));
  await view.user.click(await view.findByRole("menuitem", { name }));
}

describe("tests other modules contribute", () => {
  afterEach(cleanup);

  test("a new Weather test starts with its parameter, takes rain, and can be removed", async () => {
    const view = await renderField();
    await addTest(view, "Weather");
    expect(stored(view).all[0]).toEqual({ term: "core.glazz2d/weather", subject: "this", params: { weathers: [] } });
    expect(view.getByRole("group", { name: "When does this hold?" })).toBeTruthy();
    await view.user.click(await view.findByRole("checkbox", { name: /rain/i }));
    expect(stored(view).all[0]?.params).toEqual({ weathers: ["rain"] });
    await view.user.click(view.getByRole("button", { name: "Remove this test" }));
    expect(stored(view).all).toEqual([]);
    expect(view.getByRole("button", { name: "Add a test" })).toBeTruthy();
  });

  test("every contributed test starts with a value for each mandatory parameter and its defaults", async () => {
    const view = await renderField();
    await addTest(view, "The shop is open");
    expect(stored(view).all[0]?.params).toEqual({ shop: "", late: true });
  });

  test("a stored Weather test without its parameters stays visible, can be given rain, and can be removed", async () => {
    const view = await renderField({ all: [{ term: "core.glazz2d/weather", subject: "this" }] });
    expect(await view.findByText("Weather")).toBeTruthy();
    await view.user.click(await view.findByRole("checkbox", { name: /rain/i }));
    expect(stored(view).all[0]?.params).toEqual({ weathers: ["rain"] });
    await view.user.click(view.getByRole("button", { name: "Remove this test" }));
    expect(stored(view).all).toEqual([]);
  });

  test("a test of a module that is gone, or one described in a form the editor cannot read, stays removable", async () => {
    const view = await renderField({
      all: [
        { term: "core.glazz2d/probeunknown", subject: "this" },
        { term: "acme.broken/odd", subject: "this", params: { a: 1 } },
        { term: "core.glazz2d/weather", subject: "this", params: { weathers: "rain" } },
      ],
    });
    expect(await view.findByText("core.glazz2d/probeunknown")).toBeTruthy();
    expect(view.getByText("An odd test")).toBeTruthy();
    expect(view.getByText("Weather")).toBeTruthy();
    expect(view.getAllByRole("button", { name: "Remove this test" })).toHaveLength(3);
    await view.user.click(view.getAllByRole("button", { name: "Remove this test" })[1] as HTMLElement);
    await view.user.click(view.getAllByRole("button", { name: "Remove this test" })[0] as HTMLElement);
    await waitFor(() => expect(stored(view).all.map((part) => part.term)).toEqual(["core.glazz2d/weather"]));
    expect(view.getAllByRole("button", { name: "Remove this test" })).toHaveLength(1);
  });
});
