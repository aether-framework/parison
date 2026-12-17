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
 * Tests of the field schema model against the cases the server's tests read too: the same schema is read and written
 * alike, the same values give the same violations, the same broken schemas are refused, and no value ever changes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import type { FieldSchema, FieldViolation } from "../../contracts/fields.ts";
import {
  checkFieldValues,
  FIELD_TYPE_MAX_DEPTH,
  fieldPresetProblems,
  readFieldSchema,
  resolveField,
  writeFieldSchema,
} from "./index.ts";

/** One case of values and the violations they give. */
interface CheckCase {
  /** What the case shows. */
  readonly about: string;
  /** The values. */
  readonly values: unknown;
  /** The expected violations, in any order. */
  readonly violations: readonly { readonly path: string; readonly code: string }[];
}

/** The shared cases. */
interface FieldCases {
  /** The schema as the tests read it. */
  readonly schema: unknown;
  /** The schema as the server writes it. */
  readonly written: unknown;
  /** Values and their violations. */
  readonly checks: readonly CheckCase[];
  /** Schemas both sides refuse. */
  readonly refused: readonly { readonly about: string; readonly schema: unknown }[];
}

/** The cases, from the server module's test resources. */
const CASES = JSON.parse(
  readFileSync(
    new URL(
      "../../../../../../parison-module-api/src/test/resources/de/splatgames/parison/module/api/field/field-cases.json",
      import.meta.url,
    ),
    "utf8",
  ),
) as FieldCases;

/**
 * Reads a schema the test expects to be valid.
 *
 * @param json - its JSON form
 * @returns the schema
 */
function schemaOf(json: unknown): FieldSchema {
  const reading = readFieldSchema(json);
  assert.equal(reading.error, undefined);
  assert.ok(reading.schema !== undefined);
  return reading.schema;
}

/**
 * Lists violations as sorted `path code` lines, for comparison in any order.
 *
 * @param violations - the violations
 * @returns the lines
 */
function lines(violations: readonly { readonly path: string; readonly code: string }[]): string[] {
  return violations.map((violation) => `${violation.path} ${violation.code}`).sort();
}

/** The schema of the cases. */
const SCHEMA = schemaOf(CASES.schema);

describe("field schema model", () => {
  test("reads the schema and writes it exactly as the server does", () => {
    assert.deepEqual(writeFieldSchema(SCHEMA), CASES.written);
    assert.deepEqual(schemaOf(writeFieldSchema(SCHEMA)), SCHEMA);
    assert.deepEqual(fieldPresetProblems(SCHEMA), ["The field luck names the preset missing, which the schema lacks"]);
  });

  for (const refused of CASES.refused) {
    test(`refuses: ${refused.about}`, () => {
      const reading = readFieldSchema(refused.schema);
      assert.equal(reading.schema, undefined);
      assert.match(reading.error ?? "", /^Invalid field schema: /);
    });
  }

  for (const value of CASES.checks) {
    test(`checks: ${value.about}`, () => {
      const before = structuredClone(value.values);
      assert.deepEqual(lines(checkFieldValues(SCHEMA, value.values)), lines(value.violations));
      assert.deepEqual(value.values, before);
    });
  }

  test("applies presets inside groups in lists", () => {
    const stats = SCHEMA.fields.find((field) => field.id === "stats");
    assert.ok(stats !== undefined);
    const hp = resolveField(SCHEMA, stats).type.item?.fields.find((field) => field.id === "hp");
    assert.equal(hp?.mandatory, true);
    assert.equal(hp?.max, 999);
    assert.equal(hp?.preset, undefined);
  });

  test("refuses types nested deeper than the limit, and reads the limit itself", () => {
    const nested = (levels: number): unknown => {
      let type: unknown = { kind: "int" };
      for (let level = 0; level < levels; level++) {
        type = { kind: "list", item: type };
      }
      return { fields: [{ id: "a", label: { text: "A" }, type }] };
    };
    assert.notEqual(readFieldSchema(nested(FIELD_TYPE_MAX_DEPTH + 1)).error, undefined);
    assert.equal(readFieldSchema(nested(FIELD_TYPE_MAX_DEPTH - 1)).error, undefined);
  });

  test("custom checks see a copy, their paths go below the field, and a failing check is reported", () => {
    const schema = schemaOf({
      fields: [
        { id: "when", label: { text: "When" }, type: { kind: "custom", custom: "core.world/condition" } },
        { id: "also", label: { text: "Also" }, type: { kind: "list", item: { kind: "custom", custom: "core.world/condition" } } },
        { id: "level", label: { text: "Level" }, type: { kind: "int" } },
      ],
    });
    const values = { when: { term: "season" }, also: [{}, { term: 1 }], level: 1 };
    const before = structuredClone(values);
    const condition = (value: unknown): FieldViolation[] => {
      const object = value as Record<string, unknown>;
      const fits = "term" in object;
      object.term = "changed";
      return fits ? [] : [{ path: "term", code: "no-term", message: "Name a term" }, { path: "[0]", code: "first", message: "First" }];
    };
    assert.deepEqual(lines(checkFieldValues(schema, values, new Map([["core.world/condition", condition]]))), [
      "also[0].term no-term",
      "also[0][0] first",
    ]);
    assert.deepEqual(values, before);
    const throwing = (): FieldViolation[] => {
      throw new Error("broken");
    };
    const wrong = (): FieldViolation[] => [{ path: "x" } as FieldViolation];
    for (const broken of [throwing, wrong]) {
      assert.deepEqual(lines(checkFieldValues(schema, { when: {}, level: "1" }, new Map([["core.world/condition", broken]]))), [
        "level type",
        "when custom-failed",
      ]);
    }
    assert.deepEqual(checkFieldValues(schema, { when: 7, also: ["x"] }), []);
  });
});
