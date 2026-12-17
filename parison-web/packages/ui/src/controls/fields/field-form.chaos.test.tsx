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


import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";
import {
  addField,
  applyFieldChange,
  changeFieldKind,
  emptyFieldSchema,
  moveField,
  newField,
  parseFieldNumber,
  removeField,
  replaceField,
  type FieldKind,
  type FieldSchema,
} from "@parison/module-sdk";
import { seedRange } from "@parison/module-sdk/testing";

import { FieldForm } from "./field-form.tsx";

afterEach(cleanup);

/** The kinds the run switches between. */
const KINDS: readonly FieldKind[] = ["text", "multiline", "int", "float", "bool", "choice"];

/** What a person types into a number field: numbers, nonsense and nothing. */
const NUMBER_TEXTS: readonly string[] = ["12", "-3", "1.5", "7e2", "twelve", "1,5", "", "0"];

/**
 * Creates a seeded generator of numbers (mulberry32).
 *
 * @param seed - the seed
 * @returns a function returning the next number in [0, 1)
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/** The record the harness writes. */
interface Record_ {
  /** The values the form's changes produced. */
  values: Readonly<Record<string, unknown>>;
  /** How many changes the form emitted. */
  changes: number;
}

/**
 * Writes one emitted change into the record, outside the form's render.
 *
 * @param record - the record
 * @param values - the values the change produced
 */
function note(record: Record_, values: Readonly<Record<string, unknown>>): void {
  record.changes += 1;
  record.values = values;
}

/**
 * A form that keeps its values while the schema around it changes.
 *
 * @param props - the schema and the record
 * @returns the form
 */
function Chaos({ schema, record }: { readonly schema: FieldSchema; readonly record: Record_ }): ReactElement {
  const [values, setValues] = useState<Readonly<Record<string, unknown>>>({});
  return (
    <FieldForm
      schema={schema}
      values={values}
      onChange={(change) => {
        const next = applyFieldChange(values, change);
        note(record, next);
        setValues(next);
      }}
    />
  );
}

/**
 * Whether a typed or stored text can be seen on the page: in a control or written out.
 *
 * @param text - the text
 * @returns whether it is shown
 */
function shown(text: string): boolean {
  const controls = [...document.querySelectorAll("input, textarea")].map((element) => (element as HTMLInputElement).value);
  return controls.includes(text) || (document.body.textContent ?? "").includes(text);
}

/**
 * Whether a stored number can be seen on the page: written out, or as the text in a control that means it ("7e2" for
 * 700 while it is being typed).
 *
 * @param value - the number
 * @returns whether it is shown
 */
function shownNumber(value: number): boolean {
  const controls = [...document.querySelectorAll("input, textarea")].map((element) => (element as HTMLInputElement).value);
  return controls.some((text) => parseFieldNumber("float", text)?.value === value) || shown(String(value));
}

/**
 * Plays one seeded run: the schema changes under a person typing, and nothing typed or stored is lost or changed.
 *
 * @param seed - the seed
 */
function play(seed: number): void {
  const next = random(seed);
  const pick = <T,>(items: readonly T[]): T => items[Math.floor(next() * items.length)] as T;
  let schema = [newField("f0", "Field 0", "text"), newField("f1", "Field 1", "int"), newField("f2", "Field 2", "multiline")].reduce(
    (current, field) => addField(current, field),
    emptyFieldSchema(),
  );
  let fresh = 3;
  const record: Record_ = { values: {}, changes: 0 };
  const expected: Record<string, unknown> = {};
  const drafts = new Map<string, string>();
  const { rerender } = render(<Chaos schema={schema} record={record} />);
  const show = (): void => {
    act(() => {
      rerender(<Chaos schema={schema} record={record} />);
    });
  };
  for (let step = 0; step < 40; step += 1) {
    const roll = next();
    const field = pick(schema.fields);
    const before = record.changes;
    if (roll < 0.5) {
      const label = field.label.text;
      const box = screen.queryByRole("textbox", { name: label });
      if (box !== null && !box.hasAttribute("readonly")) {
        const kind = field.type.kind;
        const text = pick(NUMBER_TEXTS);
        // Typing what the control already shows changes nothing, and no change event fires.
        if ((kind === "int" || kind === "float") && (box as HTMLInputElement).value !== text) {
          fireEvent.change(box, { target: { value: text } });
          const parsed = parseFieldNumber(kind, text);
          if (parsed === undefined) {
            Reflect.deleteProperty(expected, field.id);
            drafts.delete(field.id);
          } else if (parsed.problem === undefined) {
            expected[field.id] = parsed.value;
            drafts.delete(field.id);
          } else {
            drafts.set(field.id, text);
          }
        } else if (kind === "text" || kind === "multiline") {
          const body = Array.from({ length: 1 + Math.floor(next() * 5) }, () => pick(["k", "q", " ", "é", "7", kind === "multiline" ? "\n" : "z"])).join("");
          const text = `v${String(seed)}s${String(step)}${body}`;
          fireEvent.change(box, { target: { value: text } });
          expected[field.id] = text;
          drafts.delete(field.id);
        }
      }
    } else if (roll < 0.75) {
      const kind = pick(KINDS);
      let changed = changeFieldKind(field, kind);
      if (kind === "choice") {
        changed = { ...changed, type: { ...changed.type, options: ["ochre", "teal"] } };
      }
      schema = replaceField(schema, field.id, changed);
      show();
      expect(record.changes, `seed ${String(seed)} step ${String(step)}: a schema change wrote values`).toBe(before);
    } else if (roll < 0.85 && schema.fields.length > 1) {
      schema = removeField(schema, field.id);
      show();
      expect(record.changes, `seed ${String(seed)} step ${String(step)}: removing a field wrote values`).toBe(before);
    } else if (roll < 0.95) {
      schema = addField(schema, newField(`f${String(fresh)}`, `Field ${String(fresh)}`, pick(KINDS)));
      fresh += 1;
      show();
    } else {
      schema = moveField(schema, field.id, Math.floor(next() * schema.fields.length));
      show();
    }
    const where = `seed ${String(seed)} step ${String(step)}`;
    expect(record.values, `${where}: stored values`).toEqual(expected);
    for (const [key, value] of Object.entries(expected)) {
      if (value !== "") {
        expect(typeof value === "number" ? shownNumber(value) : shown(value as string), `${where}: ${key} = ${JSON.stringify(value)} is not shown`).toBe(true);
      }
    }
    for (const [key, text] of drafts) {
      expect(shown(text), `${where}: the typed ${key} = ${JSON.stringify(text)} is not shown`).toBe(true);
    }
  }
  cleanup();
}

describe("FieldForm under schema changes", () => {
  test.each(seedRange(1, 200, 20))("seed %i: nothing typed or stored is lost or coerced", (seed) => {
    play(seed);
  });
});
