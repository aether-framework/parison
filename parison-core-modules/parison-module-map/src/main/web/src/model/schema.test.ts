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
 * Tests of property schemas in the browser, against the cases the server's tests read too.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import {
  checkValue,
  EMPTY_SCHEMA,
  fromTiled,
  localized,
  mergeProjectTypes,
  objectClassNames,
  readField,
  readProjectTypes,
  readSchema,
  schemaOfClass,
  tiledFormOf,
  toTiled,
} from "./schema.ts";
import type { FieldValue, SchemaField } from "./schema.ts";

/** The shared cases, as the map API's tests keep them. */
const CASES = JSON.parse(
  readFileSync(new URL("../../../../../../parison-module-map-api/src/test/resources/de/splatgames/parison/map/api/schema/schema-cases.json", import.meta.url), "utf8"),
) as {
  readonly schema: unknown;
  readonly written: unknown;
  readonly checks: readonly { readonly field: string; readonly text: string; readonly problem: { readonly code: string; readonly limit?: number } | null }[];
  readonly tiled: readonly { readonly field: string; readonly value: FieldValue; readonly text: string; readonly type: string; readonly propertyType?: string }[];
  readonly types: unknown;
  readonly classes: Readonly<Record<string, unknown>>;
  readonly objectClasses: readonly string[];
};

const SCHEMA = readSchema(CASES.schema);

/**
 * Returns a field of the shared schema.
 *
 * @param name - the field's name
 * @returns the field
 */
function field(name: string): SchemaField {
  const found = SCHEMA.fields.find((candidate) => candidate.name === name);
  assert.ok(found !== undefined, `the shared schema has a field ${name}`);
  return found;
}

describe("reading schemas", () => {
  test("every value type of the shared schema is read, with only the keys it has", () => {
    assert.equal(SCHEMA.closed, false);
    assert.deepEqual(
      SCHEMA.fields.map((entry) => entry.type),
      ["text", "multiline", "int", "float", "float", "bool", "color", "enum", "enum", "enum", "enum", "vector", "list", "class", "file", "object", "location", "map", "reference"],
    );
    assert.deepEqual(field("title"), { name: "title", type: "text", label: { en: "Title", de: "Titel", ja: "タイトル" }, required: true, pattern: "[A-Za-z ]+", maxLength: 12 });
    assert.deepEqual(field("radius"), { name: "radius", type: "float", required: false, unit: "pixels", min: 0, max: 1024, step: 0.5, default: "64" });
    assert.deepEqual(field("seasons"), { name: "seasons", type: "enum", required: false, values: ["spring", "summer", "autumn", "winter"], flags: true, storage: "int", propertyType: "Seasons" });
    assert.deepEqual(field("kinds").item, { name: "", type: "text", required: false });
    assert.deepEqual(field("where").members, { closed: false, fields: [{ name: "x", type: "float", required: false, default: "0.5" }] });
    assert.deepEqual(field("target").kinds, ["acme.npc:npc-spot"]);
    assert.equal(field("item").reference, "acme.items/item");
  });

  test("the schema exactly as the Java codec writes it reads with every field, its type and its keys", () => {
    const written = readSchema(CASES.written);
    assert.equal(written.closed, true);
    assert.deepEqual(
      written.fields.map((field) => `${field.name}:${field.type}`),
      ["title:text", "notes:multiline", "count:int", "radius:float", "hidden:bool", "tint:color", "face:enum", "seasons:enum", "offset:vector", "tags:list", "light:class", "sprite:file", "target:object", "home:location", "destination:map", "item:reference", "gradient:text"],
    );
    const seasons = written.fields.find((field) => field.name === "seasons");
    assert.equal(seasons?.flags, true);
    assert.equal(seasons?.storage, "int");
    assert.equal(written.fields.find((field) => field.name === "light")?.members?.fields[0]?.name, "intensity");
    assert.equal(written.fields.find((field) => field.name === "item")?.reference, "acme.items/item");
  });

  test("a field of an unknown value type is left out, and anything that is no schema reads as an empty open one", () => {
    assert.equal(readField({ name: "x", type: "hologram" }), null);
    assert.deepEqual(readSchema({ closed: true, fields: [{ name: "a", type: "hologram" }, { name: "b", type: "bool" }] }), { closed: true, fields: [{ name: "b", type: "bool", required: false }] });
    assert.deepEqual(readSchema(null), EMPTY_SCHEMA);
    assert.deepEqual(readSchema("fields"), EMPTY_SCHEMA);
    assert.deepEqual(readField({ type: "int", step: -1, maxLength: -3, arity: 0, label: { de: "Nur Deutsch" } }), { name: "", type: "int", required: false });
  });

  test("a label is shown in the interface language, falling back to English", () => {
    const label = field("face").label;
    assert.equal(localized(label, "de"), "Blickrichtung");
    assert.equal(localized(label, "ja-JP"), "向き");
    assert.equal(localized(label, "fr"), "Facing");
    assert.equal(localized(field("note").label, "ja"), "Note");
    assert.equal(localized(undefined, "en"), undefined);
  });
});

describe("checking values", () => {
  for (const entry of CASES.checks) {
    test(`${entry.field} = ${JSON.stringify(entry.text)} is ${entry.problem === null ? "fine" : entry.problem.code}`, () => {
      const problem = checkValue(field(entry.field), entry.text);
      assert.deepEqual(problem, entry.problem === null ? null : { field: entry.field, ...entry.problem });
    });
  }

  test("a character outside the Basic Multilingual Plane counts once toward the length", () => {
    const short: SchemaField = { name: "s", type: "text", required: false, maxLength: 2 };
    assert.equal(checkValue(short, "😀😀"), null);
    assert.deepEqual(checkValue(short, "😀😀😀"), { field: "s", code: "max-length", limit: 2 });
  });

  test("a pattern the browser cannot read checks nothing", () => {
    assert.equal(checkValue({ name: "p", type: "text", required: false, pattern: "(" }, "anything"), null);
  });

  test("white space is a value of a text and none of a number", () => {
    assert.equal(checkValue({ name: "t", type: "text", required: true }, " "), null);
    assert.deepEqual(checkValue({ name: "n", type: "int", required: true }, " "), { field: "n", code: "required" });
    assert.equal(checkValue({ name: "n", type: "int", required: false }, " "), null);
  });

  test("decimal steps allow the values on them", () => {
    assert.equal(checkValue({ name: "f", type: "float", required: false, step: 0.1 }, "0.3"), null);
  });
});

describe("Tiled's text", () => {
  for (const entry of CASES.tiled) {
    test(`${entry.field} is written as ${entry.type} ${JSON.stringify(entry.text)} and read back`, () => {
      const read = field(entry.field);
      assert.equal(toTiled(read, entry.value), entry.text);
      assert.deepEqual(fromTiled(read, entry.text), entry.value);
      assert.deepEqual(tiledFormOf(read), { type: entry.type, ...(entry.propertyType === undefined ? {} : { propertyType: entry.propertyType }) });
    });
  }

  test("an enum also takes a single name as text, and leaves out names it does not have", () => {
    assert.equal(toTiled(field("dir"), "West"), "3");
    assert.equal(toTiled(field("dir"), "Up"), "");
    assert.equal(toTiled(field("seasons"), ["summer", "fog"]), "2");
    assert.equal(toTiled(field("mood"), "calm, sad"), "calm,sad");
  });

  test("text that is no value of the field reads as null", () => {
    assert.equal(fromTiled(field("count"), "1.5"), null);
    assert.equal(fromTiled(field("radius"), "1e"), null);
    assert.equal(fromTiled(field("radius"), "Infinity"), null);
    assert.equal(fromTiled(field("lit"), "1"), null);
    assert.equal(fromTiled(field("face"), "north"), null);
    assert.equal(fromTiled(field("glow"), "1,,2"), null);
    assert.deepEqual(fromTiled(field("dir"), ""), []);
  });
});

describe("project types", () => {
  const types = readProjectTypes(CASES.types);

  test("a class of the project's types is a schema, with nested classes and enums by name or index and as flags", () => {
    for (const [name, expected] of Object.entries(CASES.classes)) {
      assert.deepEqual(schemaOfClass(types, name), readSchema(expected), name);
    }
  });

  test("an enum or an unknown name is no class", () => {
    assert.equal(schemaOfClass(types, "Direction"), null);
    assert.equal(schemaOfClass(types, "Nowhere"), null);
  });

  test("a class that contains itself, directly or through another class, nests as an empty schema there", () => {
    let schema = schemaOfClass(types, "Loop");
    let depth = 0;
    while (schema !== null && schema.fields.length > 0) {
      schema = schema.fields[0]?.members ?? null;
      depth++;
    }
    assert.equal(depth, 1);
    const pair = readProjectTypes({
      types: [
        { name: "A", type: "class", members: [{ name: "b", type: "class", propertyType: "B" }] },
        { name: "B", type: "class", members: [{ name: "a", type: "class", propertyType: "A" }] },
      ],
    });
    assert.deepEqual(schemaOfClass(pair, "A"), {
      closed: false,
      fields: [{ name: "b", type: "class", required: false, propertyType: "B", members: { closed: false, fields: [{ name: "a", type: "class", required: false, propertyType: "A", members: EMPTY_SCHEMA }] } }],
    });
  });

  test("the classes an object may take are those for objects and those that name no use", () => {
    assert.deepEqual(objectClassNames(types), CASES.objectClasses);
  });

  test("the first types document that names a type wins", () => {
    const other = readProjectTypes({ types: [{ name: "Point", type: "enum", values: ["a"] }, { name: "Extra", type: "class", members: [] }] });
    const merged = mergeProjectTypes([types, other]);
    assert.equal(merged.types.find((type) => type.name === "Point")?.type, "class");
    assert.ok(merged.types.some((type) => type.name === "Extra"));
    assert.deepEqual(readProjectTypes({ types: [{ type: "class" }, 7] }).types, []);
  });
});
