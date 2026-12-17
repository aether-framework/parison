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

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { MapClock } from "../map/MapClock.tsx";
import { PLAIN_CALENDAR } from "../model/time.ts";

/** A world with one flag and one variable. */
const SETTINGS: WorldSettingsJson = {
  calendar: PLAIN_CALENDAR,
  flags: [{ id: "f1", key: "met_mayor", description: "Met the mayor", start: false }],
  variables: [{ id: "v1", key: "gold", type: "INTEGER", description: "Gold in the chest", start: { integer: 5 } }],
  bindings: [],
};

/** The embedding module. */
const npcModule = defineModule({ id: "acme.npc", views: [] });

/**
 * Creates a view that embeds the world's field editor for one custom type and shows what it stores.
 *
 * @param custom - the custom type id
 * @param initial - the stored value
 * @returns the view
 */
function fieldView(custom: string, initial: unknown): () => ReactElement {
  return function FieldView(): ReactElement {
    const [value, setValue] = useState<unknown>(initial);
    return (
      <>
        <ProvidedOutlet slot="core.world/field-editor@1" props={{ type: { kind: "custom", custom }, value, onChange: setValue }} />
        <output aria-label="stored">{JSON.stringify(value) ?? "none"}</output>
      </>
    );
  };
}

/**
 * Renders a view in a project with the world.
 *
 * @param view - the view
 * @param inWorld - whether the view is the World module's own, as a contribution of it is, else another module's
 * @returns the rendered view
 */
async function renderIn(view: () => ReactElement, inWorld = false): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({ modules: [definition, npcModule] });
  return renderView(view, {
    documentType: inWorld ? documentType<unknown>("core.world", "probe") : documentType<unknown>("acme.npc", "npc"),
    content: {},
    module: inWorld ? definition : npcModule,
    host,
    projectWork: [{ id: "world-1", module: "core.world", type: "world", name: "World", content: SETTINGS }],
  });
}

/**
 * Reads what the embedding view stored.
 *
 * @param view - the rendered view
 * @returns the stored value
 */
function stored(view: Awaited<ReturnType<typeof renderView>>): unknown {
  const text = view.getByLabelText("stored").textContent ?? "none";
  return text === "none" ? undefined : JSON.parse(text);
}

describe("the world's field editors", () => {
  afterEach(cleanup);

  test("weekdays are picked as the weekday test picks them, and unknown keys stay", async () => {
    const view = await renderIn(fieldView("core.world/weekdays", ["monday", "gone"]));
    await view.user.click(await view.findByRole("button", { name: "Tuesday" }));
    expect(stored(view)).toEqual(["monday", "gone", "tuesday"]);
  });

  test("a flag is stored as a reference to the project's world", async () => {
    const view = await renderIn(fieldView("core.world/flag", null));
    await view.user.click(await view.findByRole("combobox"));
    await view.user.click(await view.findByRole("option", { name: /Met the mayor/ }));
    await waitFor(() => expect(stored(view)).toEqual({ world: { document: "world-1" }, flag: "f1" }));
  });

  test("a variable's value keeps its kind, and a text that is not one stays in the box", async () => {
    const view = await renderIn(fieldView("core.world/variable-value", { integer: 3 }));
    const box = (await view.findByLabelText("Value")) as HTMLInputElement;
    await view.user.type(box, "x");
    expect(view.getByText("Type a whole number.")).toBeTruthy();
    expect(box.value).toBe("3x");
    expect(stored(view)).toEqual({ integer: 3 });
    await view.user.clear(box);
    await view.user.type(box, "42");
    expect(stored(view)).toEqual({ integer: 42 });
  });

  test("a type that is not the world's is kept and said so", async () => {
    const view = await renderIn(fieldView("core.world/unknown", { any: 1 }));
    await view.findByText("This kind of value cannot be edited here; it is kept.");
    expect(stored(view)).toEqual({ any: 1 });
  });

  test("a map shows the clock only while its clock setting is on", async () => {
    const view = await renderIn(function MapStatus(): ReactElement {
      const [on, setOn] = useState(false);
      return (
        <>
          <button type="button" onClick={() => setOn(!on)}>
            toggle
          </button>
          <MapClock map={{ settings: { clock: on } }} />
        </>
      );
    }, true);
    expect(view.queryByRole("group", { name: "Game clock" })).toBeNull();
    await view.user.click(view.getByRole("button", { name: "toggle" }));
    await view.findByRole("group", { name: "Game clock" });
    expect(view.getByRole("button", { name: /Open the game clock: 00:00/ })).toBeTruthy();
  });
});
