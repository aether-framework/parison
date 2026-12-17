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


import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";
import {
  addField,
  applyFieldChange,
  changeFieldKind,
  documentType,
  emptyFieldSchema,
  FieldEditorsProvider,
  newField,
  type Field,
  type FieldChange,
  type FieldEditorProps,
  type FieldSchema,
} from "@parison/module-sdk";

import { renderView } from "@parison/module-sdk/testing";

import { FieldForm, type FieldFormProps } from "./field-form.tsx";

afterEach(cleanup);

/**
 * Builds a schema from fields.
 *
 * @param fields - the fields
 * @returns the schema
 */
function schemaOf(...fields: Field[]): FieldSchema {
  return fields.reduce((schema, field) => addField(schema, field), emptyFieldSchema());
}

/** What a harness test sees after the run. */
interface Seen {
  /** Every change the form emitted. */
  readonly changes: FieldChange[];
  /** The values now. */
  values: Readonly<Record<string, unknown>>;
}

/**
 * A form that keeps its values and records each change.
 *
 * @param props - the form properties without values and handler, plus the first values and the record
 * @returns the form
 */
function Harness(
  props: Omit<FieldFormProps, "values" | "onChange"> & { readonly initial: Readonly<Record<string, unknown>>; readonly seen: Seen },
): ReactElement {
  const { initial, seen, ...rest } = props;
  const [values, setValues] = useState(initial);
  return (
    <FieldForm
      {...rest}
      values={values}
      onChange={(change) => {
        seen.changes.push(change);
        setValues((current) => {
          const next = applyFieldChange(current, change);
          seen.values = next;
          return next;
        });
      }}
    />
  );
}

/**
 * Makes an empty record.
 *
 * @param values - the first values
 * @returns the record
 */
function seenOf(values: Readonly<Record<string, unknown>> = {}): Seen {
  return { changes: [], values };
}

describe("FieldForm accessibility", () => {
  test("every control is named by its field and says what it needs", () => {
    const voice = { ...newField("voice_actor", "Voice actor", "text"), mandatory: true, placeholder: { text: "Name, agency", translations: {} } };
    const height = { ...newField("height", "Height", "float"), unit: "cm" };
    render(<FieldForm aria-label="Character" schema={schemaOf(voice, height, newField("friendly", "Friendly", "bool"))} values={{}} onChange={() => {}} />);
    const input = screen.getByRole("textbox", { name: "Voice actor" });
    expect(input.getAttribute("placeholder")).toBe("Name, agency");
    expect(input.getAttribute("aria-required")).toBe("true");
    expect(screen.getByText("Required")).toBeTruthy();
    expect(screen.getByRole("textbox", { name: "Height" }).getAttribute("inputmode")).toBe("decimal");
    expect(screen.getByText("cm")).toBeTruthy();
    expect(screen.getByRole("checkbox", { name: "Friendly" })).toBeTruthy();
    expect(screen.getByRole("group", { name: "Character" })).toBeTruthy();
  });

  test("a problem is announced on the control it belongs to", () => {
    const level = { ...newField("level", "Level", "int"), max: 99 };
    render(<FieldForm schema={schemaOf(level)} values={{ level: 120 }} onChange={() => {}} />);
    const input = screen.getByRole("textbox", { name: "Level" });
    expect(input.getAttribute("aria-invalid")).toBe("true");
    const described = input.getAttribute("aria-describedby") ?? "";
    expect(described).not.toBe("");
    const text = described.split(" ").map((id) => document.getElementById(id)?.textContent ?? "").join(" ");
    expect(text).toContain("At most 99.");
  });

  test("the keyboard reaches every control in order", async () => {
    const user = userEvent.setup();
    render(
      <FieldForm
        schema={schemaOf(newField("name", "Name", "text"), newField("age", "Age", "int"), newField("friendly", "Friendly", "bool"))}
        values={{}}
        onChange={() => {}}
      />,
    );
    await user.tab();
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Name" }));
    await user.tab();
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Age" }));
    await user.tab();
    expect(document.activeElement).toBe(screen.getByRole("checkbox", { name: "Friendly" }));
  });

  test("a read-only field shows its value and says why it can't change", () => {
    const born = { ...newField("born", "Born", "text"), readOnly: true };
    render(<FieldForm schema={schemaOf(born)} values={{ born: "Ash village" }} onChange={() => {}} />);
    const input = screen.getByRole("textbox", { name: "Born" });
    expect(input.hasAttribute("readonly")).toBe(true);
    expect((input as HTMLInputElement).value).toBe("Ash village");
    expect(screen.getByText("Read only")).toBeTruthy();
  });
});

describe("FieldForm values", () => {
  test("typing stores the text as it is", () => {
    const seen = seenOf();
    render(<Harness schema={schemaOf(newField("name", "Name", "text"))} initial={{}} seen={seen} />);
    fireEvent.change(screen.getByRole("textbox", { name: "Name" }), { target: { value: "  Mira  " } });
    expect(seen.values).toEqual({ name: "  Mira  " });
  });

  test("a number is stored only when it is one, and the typed text stays", () => {
    const seen = seenOf();
    render(<Harness schema={schemaOf(newField("age", "Age", "int"))} initial={{}} seen={seen} />);
    const input = screen.getByRole("textbox", { name: "Age" });
    fireEvent.change(input, { target: { value: "12" } });
    expect(seen.values).toEqual({ age: 12 });
    fireEvent.change(input, { target: { value: "12a" } });
    expect(seen.values).toEqual({ age: 12 });
    expect((input as HTMLInputElement).value).toBe("12a");
    expect(screen.getByText("Enter a whole number, such as 12.")).toBeTruthy();
    fireEvent.change(input, { target: { value: "" } });
    expect(seen.values).toEqual({});
  });

  test("inside a document view, a number that is not one counts as unsaved while it is shown and is never stored", async () => {
    const seen = seenOf();
    const view = await renderView(() => <Harness schema={schemaOf(newField("age", "Age", "int"))} initial={{}} seen={seen} />, {
      documentType: documentType<unknown>("acme.npc", "npc"),
      content: {},
    });
    const input = view.getByRole("textbox", { name: "Age" }) as HTMLInputElement;
    fireEvent.change(input, { target: { value: "12" } });
    expect(seen.values).toEqual({ age: 12 });
    expect(view.document.handle.saveState.status).not.toBe("pending");
    fireEvent.change(input, { target: { value: "12a" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(seen.values).toEqual({ age: 12 });
    expect(input.value).toBe("12a");
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.change(input, { target: { value: "13" } });
    expect(seen.values).toEqual({ age: 13 });
    expect(view.document.handle.saveState.status).not.toBe("pending");
  });

  test("a float keeps the typed text while it is being written", () => {
    const seen = seenOf();
    render(<Harness schema={schemaOf(newField("speed", "Speed", "float"))} initial={{}} seen={seen} />);
    const input = screen.getByRole("textbox", { name: "Speed" }) as HTMLInputElement;
    fireEvent.change(input, { target: { value: "1." } });
    expect(input.value).toBe("1.");
    expect(seen.values).toEqual({ speed: 1 });
    fireEvent.change(input, { target: { value: "1.5" } });
    expect(seen.values).toEqual({ speed: 1.5 });
  });

  test("an inherited value shows grey with its source, and editing it gives an own value", () => {
    const seen = seenOf();
    render(
      <Harness schema={schemaOf(newField("color", "Favorite color", "text"))} initial={{}} inherited={{ color: "ochre" }} inheritedFrom="Villager" seen={seen} />,
    );
    const input = screen.getByRole("textbox", { name: "Favorite color" }) as HTMLInputElement;
    expect(input.value).toBe("ochre");
    expect(screen.getByText("From Villager")).toBeTruthy();
    fireEvent.change(input, { target: { value: "teal" } });
    expect(seen.values).toEqual({ color: "teal" });
    expect(screen.queryByText("From Villager")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Use Villager’s value" }));
    expect(seen.values).toEqual({});
  });

  test("flags that are no options any more are kept when an option is ticked", () => {
    const seen = seenOf();
    const moods = { ...newField("moods", "Moods", "flags"), type: { ...newField("moods", "Moods", "flags").type, options: ["calm", "angry"] } };
    render(<Harness schema={schemaOf(moods)} initial={{ moods: ["shy", "calm"] }} seen={seen} />);
    expect(screen.getByText("Not options any more: “shy”")).toBeTruthy();
    fireEvent.click(screen.getByRole("checkbox", { name: "angry" }));
    expect(seen.values).toEqual({ moods: ["shy", "calm", "angry"] });
    fireEvent.click(screen.getByRole("checkbox", { name: "calm" }));
    expect(seen.values).toEqual({ moods: ["shy", "angry"] });
  });

  test("a value whose field was removed is listed and discarded only on request", async () => {
    const seen = seenOf({ old: "kept", name: "Mira" });
    render(<Harness schema={schemaOf(newField("name", "Name", "text"))} initial={{ old: "kept", name: "Mira" }} seen={seen} />);
    expect(screen.getByText("Values without a field")).toBeTruthy();
    expect(screen.getByText("“kept”")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Discard" }));
    const dialog = await screen.findByRole("alertdialog");
    fireEvent.click(within(dialog).getByRole("button", { name: "Discard" }));
    expect(seen.values).toEqual({ name: "Mira" });
  });

  test("list items are added, moved and removed by keyboard-reachable buttons", () => {
    const seen = seenOf();
    render(<Harness schema={schemaOf(newField("lines", "Lines", "list"))} initial={{ lines: ["a", "b"] }} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Move item 2 up" }));
    expect(seen.values).toEqual({ lines: ["b", "a"] });
    fireEvent.click(screen.getByRole("button", { name: "Add an item" }));
    expect(seen.values).toEqual({ lines: ["b", "a", ""] });
    fireEvent.click(screen.getByRole("button", { name: "Remove item 1" }));
    expect(seen.values).toEqual({ lines: ["a", ""] });
  });

  test("a custom type is edited by the editor a module registered", () => {
    const seen = seenOf();
    const condition: Field = { ...newField("when", "Appears when", "custom"), type: { ...newField("when", "", "custom").type, custom: "core.world/condition" } };
    /**
     * A stand-in editor.
     *
     * @param props - the editor properties
     * @returns the editor
     */
    function ConditionEditor(props: FieldEditorProps): ReactElement {
      return <button type="button" id={props.id} onClick={() => props.onChange({ day: true })}>Set day</button>;
    }
    render(
      <FieldEditorsProvider editors={{ "core.world/condition": ConditionEditor }}>
        <Harness schema={schemaOf(condition)} initial={{}} seen={seen} />
      </FieldEditorsProvider>,
    );
    // The form's label names the registered editor through its id.
    fireEvent.click(screen.getByRole("button", { name: "Appears when" }));
    expect(seen.values).toEqual({ when: { day: true } });
  });

  test("a field without an editor keeps its value read-only", () => {
    render(<FieldForm schema={schemaOf(newField("portrait", "Portrait", "file"))} values={{ portrait: { asset: "a1" } }} onChange={() => {}} />);
    expect(screen.getByText("This field can’t be edited here. Its value is kept.")).toBeTruthy();
  });
});

describe("FieldForm misfits", () => {
  /** The favorite color as an enum without teal. */
  const enumColor: Field = {
    ...changeFieldKind(newField("favorite_color", "Favorite color", "text"), "choice"),
    type: { ...changeFieldKind(newField("favorite_color", "", "text"), "choice").type, options: ["ochre", "red", "blue"] },
  };

  test("a value that no longer fits is shown, not changed, and the person decides", async () => {
    const seen = seenOf({ favorite_color: "teal" });
    render(<Harness schema={schemaOf(enumColor)} initial={{ favorite_color: "teal" }} seen={seen} />);
    expect(screen.getByText("Doesn’t fit this field any more")).toBeTruthy();
    expect(screen.getByText("Stored: “teal”")).toBeTruthy();
    expect(seen.changes).toEqual([]);
    fireEvent.click(screen.getByRole("button", { name: "Keep it" }));
    expect(screen.getByText(/Kept as it is/)).toBeTruthy();
    expect(seen.values).toEqual({ favorite_color: "teal" });
    fireEvent.click(screen.getByRole("button", { name: "Decide" }));
    fireEvent.click(screen.getByRole("button", { name: "Discard" }));
    const dialog = await screen.findByRole("alertdialog");
    fireEvent.click(within(dialog).getByRole("button", { name: "Discard" }));
    expect(seen.values).toEqual({});
  });

  test("picking a value replaces the misfit only when a value is picked", () => {
    const seen = seenOf({ favorite_color: "teal" });
    render(<Harness schema={schemaOf(enumColor)} initial={{ favorite_color: "teal" }} seen={seen} />);
    fireEvent.click(screen.getByRole("button", { name: "Pick a value" }));
    expect(seen.values).toEqual({ favorite_color: "teal" });
    expect(screen.getByText("Stored: “teal”")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    expect(screen.getByRole("button", { name: "Pick a value" })).toBeTruthy();
  });

  test("a text field holding a line break is a misfit, not a silently joined line", () => {
    const seen = seenOf({ name: "Mira\nSecond" });
    render(<Harness schema={schemaOf(newField("name", "Name", "text"))} initial={{ name: "Mira\nSecond" }} seen={seen} />);
    expect(screen.getByText("Doesn’t fit this field any more")).toBeTruthy();
    expect(seen.changes).toEqual([]);
  });

  test("the schema changing under a typed number keeps the typed text visible", () => {
    const seen = seenOf();
    const age = newField("age", "Age", "int");
    const { rerender } = render(<FieldForm schema={schemaOf(age)} values={{}} onChange={(change) => seen.changes.push(change)} />);
    fireEvent.change(screen.getByRole("textbox", { name: "Age" }), { target: { value: "twelve" } });
    act(() => {
      rerender(<FieldForm schema={schemaOf(changeFieldKind(age, "bool"))} values={{}} onChange={(change) => seen.changes.push(change)} />);
    });
    expect(screen.getByText("Typed, not stored: “twelve”")).toBeTruthy();
    expect(seen.changes).toEqual([]);
  });
});
