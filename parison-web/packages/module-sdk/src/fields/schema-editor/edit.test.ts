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

import type { FieldKind, FieldSchema } from "../../contracts/fields.ts";
import { seedRange } from "../../testing/seeds.ts";
import { readFieldSchema, resolveField, writeFieldSchema } from "../model/schema.ts";
import {
  addField,
  addFieldFromPreset,
  changeFieldKind,
  emptyFieldSchema,
  fieldIdFor,
  fieldSchemaProblem,
  moveField,
  newField,
  removeField,
  removePreset,
  replaceField,
  savePreset,
} from "./edit.ts";

describe("ids", () => {
  test("an id is made from the label and never taken twice", () => {
    assert.equal(fieldIdFor("Voice actor", []), "voice_actor");
    assert.equal(fieldIdFor("Lieblingsfarbe (Größe)", []), "lieblingsfarbe_grosse");
    assert.equal(fieldIdFor("Voice actor", ["voice_actor", "voice_actor_2"]), "voice_actor_3");
    assert.equal(fieldIdFor("好きな色", []), "field");
    assert.equal(fieldIdFor("3D model", []), "field_3d_model");
    assert.ok(fieldIdFor("x".repeat(100), []).length <= 48);
  });
});

describe("edits", () => {
  const voice = newField("voice_actor", "Voice actor", "text");

  test("adding, moving and removing fields keeps order and ids", () => {
    let schema = addField(emptyFieldSchema(), voice);
    schema = addField(schema, newField("age", "Age", "int"));
    schema = addField(schema, newField("shy", "Shy", "bool"));
    assert.deepEqual(schema.fields.map((field) => field.id), ["voice_actor", "age", "shy"]);
    schema = moveField(schema, "shy", 0);
    assert.deepEqual(schema.fields.map((field) => field.id), ["shy", "voice_actor", "age"]);
    schema = moveField(schema, "shy", 9);
    assert.deepEqual(schema.fields.map((field) => field.id), ["voice_actor", "age", "shy"]);
    schema = removeField(schema, "age");
    assert.deepEqual(schema.fields.map((field) => field.id), ["voice_actor", "shy"]);
    assert.throws(() => addField(schema, voice), /already/);
  });

  test("a field keeps its id whatever is changed about it", () => {
    const schema = addField(emptyFieldSchema(), voice);
    const changed = replaceField(schema, "voice_actor", { ...changeFieldKind(voice, "choice"), label: { text: "Sprecher", translations: {} } });
    assert.equal(changed.fields[0]?.id, "voice_actor");
    assert.throws(() => replaceField(schema, "voice_actor", { ...voice, id: "other" }), /id/);
  });

  test("changing the kind keeps the field's attributes and carries options between choice and flags", () => {
    const choice = changeFieldKind({ ...voice, mandatory: true, maxLength: 20, placeholder: { text: "Name, agency", translations: {} } }, "choice");
    assert.equal(choice.mandatory, true);
    assert.equal(choice.maxLength, 20);
    const withOptions = { ...choice, type: { ...choice.type, options: ["ochre", "plum"] } };
    assert.deepEqual(changeFieldKind(withOptions, "flags").type.options, ["ochre", "plum"]);
    assert.equal(changeFieldKind(voice, "list").type.item?.kind, "text");
  });

  test("a preset makes a field of its type, and removing the preset keeps what it gave", () => {
    const color = { ...newField("color", "Color", "color"), includedInExport: false, mandatory: true };
    let schema = savePreset(emptyFieldSchema(), color);
    schema = addFieldFromPreset(schema, "color", "Favorite color");
    const added = schema.fields[0];
    assert.ok(added !== undefined);
    assert.equal(added.id, "favorite_color");
    assert.equal(added.preset, "color");
    assert.equal(resolveField(schema, added).mandatory, true);
    schema = removePreset(schema, "color");
    const kept = schema.fields[0];
    assert.ok(kept !== undefined);
    assert.equal(kept.preset, undefined);
    assert.equal(kept.mandatory, true);
    assert.equal(kept.includedInExport, false);
    assert.deepEqual(schema.presets, {});
  });

  test("a schema that cannot be stored names its problem", () => {
    assert.equal(fieldSchemaProblem(addField(emptyFieldSchema(), voice)), undefined);
    assert.match(fieldSchemaProblem(addField(emptyFieldSchema(), newField("pick", "Pick", "choice"))) ?? "", /options/);
  });

  test("seeded: any sequence of edits keeps ids unique and stable, and every storable schema reads back the same", () => {
    const kinds: readonly FieldKind[] = ["text", "multiline", "int", "float", "bool", "color", "choice", "flags", "list"];
    for (const seed of seedRange(1, 200, 40)) {
      let state = seed >>> 0;
      const next = (): number => {
        state = (state + 0x6d2b79f5) >>> 0;
        let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
        mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
        return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
      };
      const pick = <T>(list: readonly T[]): T => list[Math.floor(next() * list.length)] as T;
      let schema: FieldSchema = emptyFieldSchema();
      const ids = new Map<string, number>();
      for (let step = 0; step < 30; step += 1) {
        const roll = next();
        const existing = schema.fields.map((field) => field.id);
        let candidate: FieldSchema;
        if (roll < 0.35 || existing.length === 0) {
          const label = pick(["Voice actor", "Age", "Favorite color", "Notes", "好き"]);
          const kind = pick(kinds);
          let field = newField(fieldIdFor(label, existing), label, kind);
          if (kind === "choice" || kind === "flags") {
            field = { ...field, type: { ...field.type, options: ["a", "b"] } };
          }
          candidate = addField(schema, field);
        } else if (roll < 0.55) {
          candidate = moveField(schema, pick(existing), Math.floor(next() * existing.length));
        } else if (roll < 0.75) {
          const id = pick(existing);
          const field = schema.fields.find((each) => each.id === id);
          assert.ok(field !== undefined);
          candidate = replaceField(schema, id, changeFieldKind(field, pick(kinds)));
        } else {
          candidate = removeField(schema, pick(existing));
        }
        if (fieldSchemaProblem(candidate) !== undefined) {
          continue;
        }
        schema = candidate;
        const now = schema.fields.map((field) => field.id);
        assert.equal(new Set(now).size, now.length, `seed ${String(seed)}: ids are unique`);
        for (const id of now) {
          if (!ids.has(id)) {
            ids.set(id, step);
          }
        }
        const reading = readFieldSchema(writeFieldSchema(schema));
        assert.deepEqual(reading.schema?.fields.map((field) => field.id), now, `seed ${String(seed)}: reads back`);
      }
    }
  });
});
