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
 * A playable page for a team's own fields on characters: a schema editor, an archetype and a character that inherits
 * from it. The test plays it through the way a lead and a writer would.
 *
 * @packageDocumentation
 */

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, expect, test } from "vitest";
import { applyFieldChange, emptyFieldSchema, newField, savePreset, type FieldSchema } from "@parison/module-sdk";

import { FieldForm } from "./field-form.tsx";
import { FieldSchemaEditor } from "./field-schema-editor.tsx";

afterEach(cleanup);

/** What the page stores, for the test to read. */
interface Store {
  schema: FieldSchema;
  villager: Readonly<Record<string, unknown>>;
  mira: Readonly<Record<string, unknown>>;
}

/**
 * Writes part of what the page stores into the store, outside the page's render.
 *
 * @param store - the store
 * @param part - what changed
 */
function save(store: Store, part: Partial<Store>): void {
  Object.assign(store, part);
}

/**
 * The page: the field editor, the archetype Villager and the character Mira, who inherits from it.
 *
 * @param props - the store the page writes to
 * @returns the page
 */
function Workshop({ store }: { readonly store: Store }): ReactElement {
  const [schema, setSchema] = useState(store.schema);
  const [villager, setVillager] = useState(store.villager);
  const [mira, setMira] = useState(store.mira);
  return (
    <main>
      <FieldSchemaEditor
        schema={schema}
        onChange={(next) => {
          save(store, { schema: next });
          setSchema(next);
        }}
      />
      <FieldForm
        aria-label="Villager"
        schema={schema}
        values={villager}
        onChange={(change) => {
          const next = applyFieldChange(villager, change);
          save(store, { villager: next });
          setVillager(next);
        }}
      />
      <FieldForm
        aria-label="Mira"
        schema={schema}
        values={mira}
        inherited={villager}
        inheritedFrom="Villager"
        onChange={(change) => {
          const next = applyFieldChange(mira, change);
          save(store, { mira: next });
          setMira(next);
        }}
      />
    </main>
  );
}

/**
 * Picks an option of a select by its label, from the keyboard.
 *
 * @param trigger - the select's trigger
 * @param option - the option's label
 */
async function choose(trigger: HTMLElement, option: string): Promise<void> {
  const user = userEvent.setup();
  trigger.focus();
  await user.keyboard("{Enter}");
  await user.click(await screen.findByRole("option", { name: option }));
}

test("a lead adds fields, a value is inherited and overridden, and a value that stops fitting is kept until decided", async () => {
  const store: Store = { schema: savePreset(emptyFieldSchema(), newField("color", "Color", "text")), villager: {}, mira: {} };
  render(<Workshop store={store} />);

  // Jonas adds "Voice actor": text, required, included in export, with a placeholder.
  fireEvent.click(screen.getByRole("button", { name: "Add a field" }));
  fireEvent.change(screen.getByRole("textbox", { name: "Name of the new field" }), { target: { value: "Voice actor" } });
  fireEvent.click(screen.getByRole("button", { name: "Add" }));
  fireEvent.click(screen.getByRole("checkbox", { name: "Required" }));
  fireEvent.change(screen.getByRole("textbox", { name: "Placeholder" }), { target: { value: "Name, agency" } });
  expect(screen.getByRole("checkbox", { name: "Included in export" }).getAttribute("aria-checked")).toBe("true");
  fireEvent.click(screen.getByRole("button", { name: "Done" }));
  expect(store.schema.fields[0]).toMatchObject({ id: "voice_actor", mandatory: true, includedInExport: true, placeholder: { text: "Name, agency" } });

  // He adds "Favorite color" from the preset "Color".
  fireEvent.click(screen.getByRole("button", { name: "Add a field" }));
  await choose(screen.getByRole("combobox", { name: "Start from" }), "Color");
  fireEvent.change(screen.getByRole("textbox", { name: "Name of the new field" }), { target: { value: "Favorite color" } });
  fireEvent.click(screen.getByRole("button", { name: "Add" }));
  fireEvent.click(screen.getByRole("button", { name: "Done" }));
  expect(store.schema.fields[1]).toMatchObject({ id: "favorite_color", preset: "color" });

  // On the archetype Villager he sets "ochre"; Mira shows it grey, from Villager.
  const villager = screen.getByRole("group", { name: "Villager" });
  expect(within(villager).getByRole("textbox", { name: "Voice actor" }).getAttribute("placeholder")).toBe("Name, agency");
  fireEvent.change(within(villager).getByRole("textbox", { name: "Favorite color" }), { target: { value: "ochre" } });
  const mira = (): HTMLElement => screen.getByRole("group", { name: "Mira" });
  const miraColor = within(mira()).getByRole("textbox", { name: "Favorite color" }) as HTMLInputElement;
  expect(miraColor.value).toBe("ochre");
  expect(miraColor.className).toContain("text-muted-foreground");
  expect(within(mira()).getByText("From Villager")).toBeTruthy();

  // Mira overrides it.
  fireEvent.change(miraColor, { target: { value: "teal" } });
  expect(store.mira).toEqual({ favorite_color: "teal" });

  // Jonas changes the field to a choice without teal. Nothing is stored until the choice has options.
  fireEvent.click(screen.getByRole("button", { name: "Edit Favorite color" }));
  await choose(screen.getByRole("combobox", { name: "Kind" }), "One of a list");
  expect(store.schema.fields[1]?.type.kind).toBe("text");
  fireEvent.change(screen.getByRole("textbox", { name: "Options" }), { target: { value: "ochre\nred\nblue" } });
  expect(store.schema.fields[1]?.type).toMatchObject({ kind: "choice", options: ["ochre", "red", "blue"] });
  expect(store.schema.fields[1]?.preset).toBeUndefined();

  // Mira's value is kept and shown as no longer fitting; she decides to keep it.
  expect(store.mira).toEqual({ favorite_color: "teal" });
  expect(within(mira()).getByText("Doesn’t fit this field any more")).toBeTruthy();
  expect(within(mira()).getByText("Stored: “teal”")).toBeTruthy();
  expect(within(mira()).getByRole("button", { name: "Pick a value" })).toBeTruthy();
  expect(within(mira()).getByRole("button", { name: "Discard" })).toBeTruthy();
  fireEvent.click(within(mira()).getByRole("button", { name: "Keep it" }));
  expect(store.mira).toEqual({ favorite_color: "teal" });
  expect(store.villager).toEqual({ favorite_color: "ochre" });

  // The villager's default is removed; Mira keeps her own value.
  fireEvent.click(within(villager).getByRole("button", { name: "Clear Favorite color" }));
  expect(store.villager).toEqual({});
  expect(store.mira).toEqual({ favorite_color: "teal" });
});
