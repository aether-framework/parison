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

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";
import { addField, emptyFieldSchema, fieldSchemaProblem, newField, savePreset, type FieldSchema } from "@parison/module-sdk";

import { FieldSchemaEditor, type FieldSchemaDrafts } from "./field-schema-editor.tsx";

afterEach(cleanup);

/** The record a harness writes. */
interface Seen {
  /** Every schema the editor emitted. */
  readonly emitted: FieldSchema[];
}

/**
 * An editor that keeps its schema and records each one it emits.
 *
 * @param props - the first schema and the record
 * @returns the editor
 */
function Harness({ initial, seen }: { readonly initial: FieldSchema; readonly seen: Seen }): ReactElement {
  const [schema, setSchema] = useState(initial);
  return (
    <FieldSchemaEditor
      schema={schema}
      onChange={(next) => {
        seen.emitted.push(next);
        setSchema(next);
      }}
    />
  );
}

/**
 * The last schema emitted.
 *
 * @param seen - the record
 * @returns the schema
 */
function last(seen: Seen): FieldSchema {
  const schema = seen.emitted.at(-1);
  if (schema === undefined) {
    throw new Error("Nothing was emitted");
  }
  return schema;
}

/**
 * Picks an option of a select by its label, from the keyboard.
 *
 * @param name - the select's accessible name
 * @param option - the option's label
 */
async function choose(name: string, option: string): Promise<void> {
  const user = userEvent.setup();
  screen.getByRole("combobox", { name }).focus();
  await user.keyboard("{Enter}");
  await user.click(await screen.findByRole("option", { name: option }));
}

/**
 * An editor whose drafts are kept by its parent, as a module keeps them in view state, and that can be unmounted and
 * mounted again the way a tab switch does.
 *
 * @param props - the first schema and the record
 * @returns the editor and a button that hides or shows it
 */
function KeptHarness({ initial, seen }: { readonly initial: FieldSchema; readonly seen: Seen }): ReactElement {
  const [schema, setSchema] = useState(initial);
  const [drafts, setDrafts] = useState<FieldSchemaDrafts | undefined>(undefined);
  const [shown, setShown] = useState(true);
  return (
    <>
      <button type="button" onClick={() => setShown((current) => !current)}>
        {shown ? "Leave" : "Return"}
      </button>
      {shown ? (
        <FieldSchemaEditor
          schema={schema}
          drafts={drafts}
          onDraftsChange={setDrafts}
          onChange={(next) => {
            seen.emitted.push(next);
            setSchema(next);
          }}
        />
      ) : null}
    </>
  );
}

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function seeded(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

describe("FieldSchemaEditor drafts", () => {
  test("a held field survives leaving and returning, and says what is wrong", async () => {
    const seen: Seen = { emitted: [] };
    render(<KeptHarness initial={addField(emptyFieldSchema(), newField("mood", "Mood", "text"))} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Edit Mood" }));
    await choose("Kind", "One of a list");
    fireEvent.click(screen.getByRole("button", { name: "Leave" }));
    fireEvent.click(screen.getByRole("button", { name: "Return" }));
    expect(seen.emitted).toEqual([]);
    // Still open: the mark says it is not stored and the settings say why.
    expect(screen.getByText("Not saved yet")).toBeTruthy();
    expect(screen.getByText(/Not saved yet: Add at least one option\./)).toBeTruthy();
    expect(screen.getByRole("combobox", { name: "Kind" }).textContent).toContain("One of a list");
    fireEvent.change(screen.getByRole("textbox", { name: "Options" }), { target: { value: "calm" } });
    expect(last(seen).fields[0]?.type).toMatchObject({ kind: "choice", options: ["calm"] });
    expect(screen.queryByText(/Not saved yet/)).toBeNull();
  });

  test("a new field's typed name and options survive leaving and returning", async () => {
    const seen: Seen = { emitted: [] };
    render(<KeptHarness initial={emptyFieldSchema()} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Add a field" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Name of the new field" }), { target: { value: "Temper" } });
    await choose("Kind", "One of a list");
    fireEvent.change(screen.getByRole("textbox", { name: "Options" }), { target: { value: "calm\nwild" } });
    fireEvent.click(screen.getByRole("button", { name: "Leave" }));
    fireEvent.click(screen.getByRole("button", { name: "Return" }));
    expect((screen.getByRole("textbox", { name: "Name of the new field" }) as HTMLInputElement).value).toBe("Temper");
    expect((screen.getByRole("textbox", { name: "Options" }) as HTMLTextAreaElement).value).toBe("calm\nwild");
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(last(seen).fields[0]?.type).toMatchObject({ kind: "choice", options: ["calm", "wild"] });
  });

  test.each([1, 2, 3, 4, 5])("seed %i: typed options are never gone without the person's decision", (seed) => {
    const random = seeded(seed);
    const seen: Seen = { emitted: [] };
    const mood = newField("mood", "Mood", "choice");
    const start = addField(emptyFieldSchema(), { ...mood, type: { ...mood.type, options: ["calm"] } });
    render(<KeptHarness initial={start} seen={seen} />);
    const words = ["calm", "angry", "sad", "wild"];
    let typed = ["calm"];
    let mounted = true;
    let open = false;
    for (let step = 0; step < 24; step += 1) {
      const roll = random();
      if (roll < 0.25) {
        fireEvent.click(screen.getByRole("button", { name: mounted ? "Leave" : "Return" }));
        mounted = !mounted;
      } else if (!mounted) {
        continue;
      } else if (roll < 0.5) {
        fireEvent.click(screen.getByRole("button", { name: "Edit Mood" }));
        open = !open;
      } else if (open) {
        typed = words.filter(() => random() < 0.4);
        fireEvent.change(screen.getByRole("textbox", { name: "Options" }), { target: { value: typed.join("\n") } });
      }
      if (!mounted) {
        continue;
      }
      if (open) {
        expect((screen.getByRole("textbox", { name: "Options" }) as HTMLTextAreaElement).value.split("\n").filter((line) => line !== "")).toEqual(typed);
      }
      if (typed.length === 0) {
        expect(screen.getAllByText(/Not saved yet/).length).toBeGreaterThan(0);
        // Wherever the person looks, the reason is on screen: in the open settings or on the closed row.
        expect(screen.getByText(/Not saved yet: Add at least one option\./)).toBeTruthy();
      } else {
        const stored = seen.emitted.at(-1)?.fields[0]?.type ?? start.fields[0]?.type;
        expect(stored).toMatchObject({ options: typed });
        expect(screen.queryByText(/Not saved yet/)).toBeNull();
      }
    }
  });
});

describe("FieldSchemaEditor", () => {
  test("an empty schema says what to do first", () => {
    render(<FieldSchemaEditor schema={emptyFieldSchema()} onChange={() => {}} />);
    expect(screen.getByText(/No fields yet/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Add a field" })).toBeTruthy();
  });

  test("a field is added with a name and a kind, and gets an id from its name", () => {
    const seen: Seen = { emitted: [] };
    render(<Harness initial={emptyFieldSchema()} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Add a field" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Name of the new field" }), { target: { value: "Voice actor" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    const field = last(seen).fields[0];
    expect(field?.id).toBe("voice_actor");
    expect(field?.type.kind).toBe("text");
    expect(fieldSchemaProblem(last(seen))).toBeUndefined();
  });

  test("attributes are edited and each stored schema reads back", () => {
    const seen: Seen = { emitted: [] };
    render(<Harness initial={addField(emptyFieldSchema(), newField("voice_actor", "Voice actor", "text"))} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Edit Voice actor" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "Required" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Placeholder" }), { target: { value: "Name, agency" } });
    fireEvent.click(screen.getByRole("checkbox", { name: "Included in export" }));
    const field = last(seen).fields[0];
    expect(field?.mandatory).toBe(true);
    expect(field?.placeholder?.text).toBe("Name, agency");
    expect(field?.includedInExport).toBe(false);
    for (const schema of seen.emitted) {
      expect(fieldSchemaProblem(schema)).toBeUndefined();
    }
  });

  test("a field that can't be stored yet is held with its problem, never emitted", async () => {
    const seen: Seen = { emitted: [] };
    render(<Harness initial={addField(emptyFieldSchema(), newField("mood", "Mood", "text"))} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Edit Mood" }));
    await choose("Kind", "One of a list");
    expect(seen.emitted).toEqual([]);
    expect(screen.getByText(/Add at least one option\./)).toBeTruthy();
    fireEvent.change(screen.getByRole("textbox", { name: "Options" }), { target: { value: "calm\nangry\n" } });
    expect(last(seen).fields[0]?.type).toMatchObject({ kind: "choice", options: ["calm", "angry"] });
  });

  test("fields are ordered with buttons and the move is announced", () => {
    const seen: Seen = { emitted: [] };
    const schema = [newField("a", "Alpha", "text"), newField("b", "Beta", "text")].reduce((current, field) => addField(current, field), emptyFieldSchema());
    render(<Harness initial={schema} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Move Beta up" }));
    expect(last(seen).fields.map((field) => field.id)).toEqual(["b", "a"]);
    expect(screen.getByText("Beta moved to position 1 of 2.")).toBeTruthy();
  });

  test("removing a field asks first and says that stored values stay", async () => {
    const seen: Seen = { emitted: [] };
    render(<Harness initial={addField(emptyFieldSchema(), newField("mood", "Mood", "text"))} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Remove Mood" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText(/Values already stored stay/)).toBeTruthy();
    fireEvent.click(within(dialog).getByRole("button", { name: "Remove field" }));
    expect(last(seen).fields).toEqual([]);
  });

  test("a field is added from a preset and a field is saved as one", async () => {
    const seen: Seen = { emitted: [] };
    const color = newField("color", "Color", "color");
    const schema = savePreset(addField(emptyFieldSchema(), newField("height", "Height", "float")), color);
    render(<Harness initial={schema} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Add a field" }));
    await choose("Start from", "Color");
    fireEvent.change(screen.getByRole("textbox", { name: "Name of the new field" }), { target: { value: "Favorite color" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    const added = last(seen).fields.find((field) => field.id === "favorite_color");
    expect(added?.preset).toBe("color");
    expect(added?.type.kind).toBe("color");
    fireEvent.click(screen.getByRole("button", { name: "Edit Height" }));
    fireEvent.click(screen.getByRole("button", { name: "Save as preset" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Name of the preset" }), { target: { value: "Length" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(Object.keys(last(seen).presets)).toEqual(["color", "length"]);
  });

  test("changing the kind of a field from a preset keeps the preset's settings as its own", async () => {
    const seen: Seen = { emitted: [] };
    const preset = { ...newField("color", "Color", "text"), mandatory: true };
    const schema = savePreset(emptyFieldSchema(), preset);
    const linked = { ...newField("favorite_color", "Favorite color", "text"), preset: "color" };
    render(<Harness initial={addField(schema, linked)} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Edit Favorite color" }));
    await choose("Kind", "Long text");
    const field = last(seen).fields[0];
    expect(field?.preset).toBeUndefined();
    expect(field?.mandatory).toBe(true);
    expect(field?.type.kind).toBe("multiline");
  });
});
