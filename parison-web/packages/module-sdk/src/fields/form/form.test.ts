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


import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { Field, FieldSchema, FieldType } from "../../contracts/fields.ts";
import { seedRange } from "../../testing/seeds.ts";
import { parseFieldNumber } from "./numbers.ts";
import { applyFieldChange, fieldPathText, fieldValueAt } from "./paths.ts";
import { checkFieldForm } from "./report.ts";

/**
 * Makes a type.
 *
 * @param kind - the kind
 * @param more - further parts
 * @returns the type
 */
function type(kind: FieldType["kind"], more: Partial<FieldType> = {}): FieldType {
  return { kind, options: [], fields: [], documentTypes: [], ...more };
}

/**
 * Makes a field.
 *
 * @param id - the id
 * @param fieldType - the type
 * @param more - further attributes
 * @returns the field
 */
function field(id: string, fieldType: FieldType, more: Partial<Field> = {}): Field {
  return { id, label: { text: id, translations: {} }, type: fieldType, mandatory: false, readOnly: false, includedInExport: true, ...more };
}

/** A schema with every place a value can sit. */
const SCHEMA: FieldSchema = {
  fields: [
    field("voice", type("text"), { mandatory: true }),
    field("color", type("choice", { options: ["ochre", "plum"] })),
    field("stats", type("list", { item: type("group", { fields: [field("hp", type("int"))] }) })),
  ],
  presets: {},
};

describe("paths", () => {
  test("a path reads as the violations name it", () => {
    assert.equal(fieldPathText(["stats", 1, "hp"]), "stats[1].hp");
    assert.equal(fieldPathText([]), "");
    assert.equal(fieldPathText([0]), "[0]");
  });

  test("a change sets one value and keeps every other one, even values without a field", () => {
    const values = { voice: "Ana", gone: { kept: true }, stats: [{ hp: 3 }, { hp: 4 }] };
    const changed = applyFieldChange(values, { path: ["stats", 1, "hp"], value: 9 });
    assert.deepEqual(changed, { voice: "Ana", gone: { kept: true }, stats: [{ hp: 3 }, { hp: 9 }] });
    assert.deepEqual(values.stats[1], { hp: 4 }, "the input is not changed");
    assert.equal(changed.gone, values.gone, "untouched branches are shared, not copied");
  });

  test("a removal removes exactly one key or one list item", () => {
    const values = { voice: "Ana", stats: [{ hp: 3 }, { hp: 4 }, { hp: 5 }] };
    assert.deepEqual(applyFieldChange(values, { path: ["voice"], remove: true }), { stats: values.stats });
    assert.deepEqual(applyFieldChange(values, { path: ["stats", 1], remove: true }), { voice: "Ana", stats: [{ hp: 3 }, { hp: 5 }] });
  });

  test("a change below a value that is no container is refused instead of replacing the value", () => {
    assert.throws(() => applyFieldChange({ stats: "teal" }, { path: ["stats", 0, "hp"], value: 1 }), TypeError);
    assert.throws(() => applyFieldChange({ stats: [1] }, { path: ["stats", "hp"], value: 1 }), TypeError);
    assert.throws(() => applyFieldChange({ stats: [] }, { path: ["stats", 3], value: 1 }), RangeError);
  });

  test("missing containers are made on the way", () => {
    assert.deepEqual(applyFieldChange({}, { path: ["stats", 0, "hp"], value: 1 }), { stats: [{ hp: 1 }] });
    assert.deepEqual(applyFieldChange(undefined, { path: ["voice"], value: "Ana" }), { voice: "Ana" });
  });

  test("reading a path never fails", () => {
    assert.equal(fieldValueAt({ stats: [{ hp: 3 }] }, ["stats", 0, "hp"]), 3);
    assert.equal(fieldValueAt({ stats: "teal" }, ["stats", 0, "hp"]), undefined);
    assert.equal(fieldValueAt(null, ["voice"]), undefined);
  });

  test("seeded: any sequence of changes keeps every value it did not address", () => {
    for (const seed of seedRange(1, 200, 40)) {
      let state = seed >>> 0;
      const next = (): number => {
        state = (state + 0x6d2b79f5) >>> 0;
        let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
        mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
        return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
      };
      let values: Record<string, unknown> = {};
      const model = new Map<string, unknown>();
      for (let step = 0; step < 40; step += 1) {
        const key = `k${String(Math.floor(next() * 6))}`;
        if (next() < 0.3) {
          values = applyFieldChange(values, { path: [key], remove: true });
          model.delete(key);
        } else {
          const value = next() < 0.5 ? Math.floor(next() * 100) : `t${String(step)}`;
          values = applyFieldChange(values, { path: [key], value });
          model.set(key, value);
        }
        assert.deepEqual(values, Object.fromEntries(model), `seed ${String(seed)} step ${String(step)}`);
      }
    }
  });
});

describe("numbers", () => {
  test("only the literal forms of numbers are taken; nothing is rounded", () => {
    assert.deepEqual(parseFieldNumber("int", "12"), { value: 12 });
    assert.deepEqual(parseFieldNumber("int", " -7 "), { value: -7 });
    assert.deepEqual(parseFieldNumber("int", "12.0"), { problem: "whole" });
    assert.deepEqual(parseFieldNumber("int", "12a"), { problem: "whole" });
    assert.deepEqual(parseFieldNumber("int", "9007199254740992"), { problem: "range" });
    assert.deepEqual(parseFieldNumber("float", "1.5"), { value: 1.5 });
    assert.deepEqual(parseFieldNumber("float", ".5"), { value: 0.5 });
    assert.deepEqual(parseFieldNumber("float", "1e3"), { value: 1000 });
    assert.deepEqual(parseFieldNumber("float", "1,5"), { problem: "number" });
    assert.deepEqual(parseFieldNumber("float", "1e999"), { problem: "range" });
    assert.equal(parseFieldNumber("int", "  "), undefined);
  });
});

describe("report", () => {
  test("a value of another type does not fit, one out of bounds is only invalid", () => {
    const schema: FieldSchema = {
      fields: [field("level", type("int"), { max: 10 }), field("color", type("choice", { options: ["ochre"] }))],
      presets: {},
    };
    const report = checkFieldForm(schema, { level: 11, color: "teal" });
    assert.equal(report.misfit(["level"]), false);
    assert.deepEqual(report.at(["level"]).map((violation) => violation.code), ["max"]);
    assert.equal(report.misfit(["color"]), true);
    assert.equal(checkFieldForm(schema, { level: "11" }).misfit(["level"]), true);
  });

  test("values without a field are listed, and a text with a line break in a one-line field does not fit", () => {
    const report = checkFieldForm(SCHEMA, { voice: "two\nlines", old: 1, stats: [{ hp: "x", extra: 2 }] });
    assert.deepEqual(report.unknown, ["old"]);
    assert.equal(report.misfit(["voice"]), true);
    assert.equal(report.misfit(["stats", 0, "hp"]), true);
    assert.deepEqual(report.at(["stats", 0, "extra"]).map((violation) => violation.code), ["unknown-field"]);
  });

  test("a mandatory value that is missing is required, not a misfit", () => {
    const report = checkFieldForm(SCHEMA, {});
    assert.deepEqual(report.at(["voice"]).map((violation) => violation.code), ["required"]);
    assert.equal(report.misfit(["voice"]), false);
  });

  test("the report never changes the values", () => {
    const values = { voice: 3, stats: [{ hp: 1.5 }] };
    const copy = structuredClone(values);
    checkFieldForm(SCHEMA, values);
    assert.deepEqual(values, copy);
  });
});
