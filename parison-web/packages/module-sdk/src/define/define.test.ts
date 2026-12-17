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
 * Tests of defining a module UI and its document types.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentTypeRef, ModuleUiDefinition, ViewComponent } from "../contracts/module.ts";
import { ModuleDefinitionError } from "../contracts/module.ts";
import { SLOT_ID_PATTERN } from "../contracts/slots.ts";
import { defineModule, documentType } from "./define.ts";
import { boundModule, defineMessages } from "../context/i18n.ts";

/**
 * A view component that is never rendered.
 *
 * @returns nothing
 */
const NoView: ViewComponent = () => null;

/**
 * Loads {@link NoView}.
 *
 * @returns the component
 */
const load = async (): Promise<ViewComponent> => NoView;

/** A document type of the module the tests define. */
const TABLE = documentType<{ readonly rows: readonly string[] }>("acme.tables", "table");

/**
 * Runs a definition that must fail and returns its problems.
 *
 * @param definition - the definition, possibly ill-typed
 * @returns the problems
 */
function problemsOf(definition: unknown): readonly string[] {
  try {
    defineModule(definition as ModuleUiDefinition);
  } catch (error) {
    assert.ok(error instanceof ModuleDefinitionError, String(error));
    return error.problems;
  }
  assert.fail("defineModule accepted the definition");
}

describe("documentType", () => {
  test("names the module and the type and freezes itself and its options", () => {
    const parse = (content: unknown): { readonly rows: readonly string[] } => content as { readonly rows: readonly string[] };
    const options = { parse };
    const type = documentType("acme.tables", "table", options);
    assert.equal(type.module, "acme.tables");
    assert.equal(type.name, "table");
    assert.equal(type.options.parse, parse);
    assert.notEqual(type.options, options);
    assert.equal(Object.isFrozen(type), true);
    assert.equal(Object.isFrozen(type.options), true);
    assert.deepEqual(Object.keys(type), ["module", "name", "options"]);
  });

  test("has empty frozen options when it gets none", () => {
    assert.deepEqual(TABLE.options, {});
    assert.equal(Object.isFrozen(TABLE.options), true);
  });

  test("leaves the caller's options alone", () => {
    const options: { parse?: (content: unknown) => unknown } = {};
    documentType("acme.tables", "table", options);
    assert.equal(Object.isFrozen(options), false);
    options.parse = (content) => content;
    assert.deepEqual(TABLE.options, {});
  });

  test("refuses a module id or a type name that breaks the server's rules", () => {
    assert.throws(() => documentType("tables", "table"), /the module "tables" does not match/);
    assert.throws(() => documentType("Acme.tables", "table"), /the module "Acme.tables" does not match/);
    assert.throws(() => documentType("acme.tables", "Table"), /the name "Table" does not match/);
    assert.throws(() => documentType("acme.tables", "a.b"), /the name "a.b" does not match/);
    assert.throws(() => documentType("acme.tables", "x".repeat(65)), /does not match/);
  });

  test("refuses options that are not functions", () => {
    assert.throws(
      () => documentType("acme.tables", "table", { parse: "json" } as never),
      { message: 'documentType: the option parse of "acme.tables/table" is not a function' },
    );
    assert.throws(() => documentType("acme.tables", "table", 3 as never), /are not an object/);
  });
});

describe("defineModule", () => {
  test("returns a frozen copy with frozen views and leaves the input alone", () => {
    const view = { id: "table-editor", documentType: TABLE, load };
    const input = { id: "acme.tables", views: [view] };
    const definition = defineModule(input);
    assert.notEqual(definition, input);
    assert.equal(Object.isFrozen(definition), true);
    assert.equal(Object.isFrozen(definition.views), true);
    assert.equal(Object.isFrozen(definition.views[0]), true);
    assert.deepEqual(definition, { id: "acme.tables", views: [view] });
    assert.equal(Object.isFrozen(input), false);
    assert.equal(Object.isFrozen(view), false);
    assert.equal(definition.views[0]?.documentType, TABLE);
    assert.equal("messages" in definition, false);
  });

  test("keeps who shows a view's suggestions and refuses anything but own or shell", () => {
    const other = documentType("acme.tables", "sheet");
    const definition = defineModule({
      id: "acme.tables",
      views: [
        { id: "table", documentType: TABLE, load, suggestions: "own" },
        { id: "sheet", documentType: other, load },
      ],
    });
    assert.equal(definition.views[0]?.suggestions, "own");
    assert.equal("suggestions" in (definition.views[1] ?? {}), false);
    assert.deepEqual(problemsOf({ id: "acme.tables", views: [{ id: "table", documentType: TABLE, load, suggestions: "inline" }] }), [
      'views[0].suggestions "inline" is neither "own" nor "shell"',
    ]);
  });

  test("accepts a module without views", () => {
    assert.deepEqual(defineModule({ id: "acme.empty", views: [] }), { id: "acme.empty", views: [] });
  });

  test("collects every problem, in the order the definition is checked", () => {
    const other = documentType("acme.other", "table");
    const literal = Object.freeze({ module: "acme.tables", name: "sheet" }) as unknown as DocumentTypeRef<unknown>;
    const problems = problemsOf({
      id: "acme.tables",
      views: [
        { id: "table-editor", documentType: TABLE, load },
        { id: "Table", documentType: other, load },
        { id: "table-editor", documentType: TABLE, load: "./TableEditor.tsx" },
        { id: "sheet", documentType: literal, load },
        { id: "bad-type", documentType: { module: "acme.tables", name: "Bad" }, load },
        "view",
        { id: "no-type", load },
      ],
    });
    assert.deepEqual(problems, [
      'views[1].id "Table" does not match ^[a-z][a-z0-9-]{0,47}$',
      'views[1].documentType belongs to the module "acme.other", not to "acme.tables"',
      'views[2].id "table-editor" is used by views[0] already',
      'views[2] is a second view of the document type "table" after views[0]',
      "views[2].load is not a function",
      "views[3].documentType has no options; create it with documentType(module, name)",
      'views[4].documentType.name "Bad" does not match ^(?=.{1,64}$)[a-z][a-z0-9]*(-[a-z0-9]+)*$',
      "views[4].documentType has no options; create it with documentType(module, name)",
      "views[5] is not an object",
      "views[6].documentType is not a document type; create it with documentType(module, name)",
    ]);
  });

  test("reports a bad module id together with the problems it causes", () => {
    let caught: unknown;
    try {
      defineModule({ id: "Tables", views: [{ id: "table-editor", documentType: TABLE, load }] });
    } catch (error) {
      caught = error;
    }
    assert.ok(caught instanceof ModuleDefinitionError);
    assert.equal(caught.name, "ModuleDefinitionError");
    assert.deepEqual(caught.problems, [
      'id "Tables" does not match ^(?=.{1,64}$)[a-z][a-z0-9]*(-[a-z0-9]+)*(\\.[a-z][a-z0-9]*(-[a-z0-9]+)*)+$',
      'views[0].documentType belongs to the module "acme.tables", not to "Tables"',
    ]);
    assert.equal(Object.isFrozen(caught.problems), true);
    assert.match(caught.message, /^The module UI definition of "Tables" is invalid:\n- id "Tables"/);
  });

  test("refuses what is not a definition at all", () => {
    assert.deepEqual(problemsOf(null), ["the definition is not an object"]);
    assert.deepEqual(problemsOf({ id: "acme.tables" }), ["views is not an array"]);
    assert.deepEqual(problemsOf({ id: 7, views: [] }), ["id 7 does not match ^(?=.{1,64}$)[a-z][a-z0-9]*(-[a-z0-9]+)*(\\.[a-z][a-z0-9]*(-[a-z0-9]+)*)+$"]);
  });

  test("binds strings without a namespace to the module", () => {
    const messages = defineMessages({ en: { title: "Tables" } });
    assert.equal(boundModule(messages), null);
    const definition = defineModule({ id: "acme.tables", messages, views: [] });
    assert.equal(definition.messages, messages);
    assert.equal(boundModule(messages), "acme.tables");
    defineModule({ id: "acme.tables", messages, views: [] });
    assert.equal(boundModule(messages), "acme.tables");
  });

  test("accepts strings whose namespace is the module id, and leaves them unbound", () => {
    const messages = defineMessages({ en: { title: "Tables" } }, { namespace: "acme.tables" });
    defineModule({ id: "acme.tables", messages, views: [] });
    assert.equal(boundModule(messages), null);
  });

  test("refuses strings of another namespace or another module", () => {
    const foreign = defineMessages({ en: { title: "Kit" } }, { namespace: "parison.ui" });
    assert.deepEqual(problemsOf({ id: "acme.tables", messages: foreign, views: [] }), [
      'messages.namespace "parison.ui" is neither null nor the module id "acme.tables"',
    ]);
    const shared = defineMessages({ en: { title: "Tables" } });
    defineModule({ id: "acme.tables", messages: shared, views: [] });
    assert.deepEqual(problemsOf({ id: "acme.sheets", messages: shared, views: [] }), [
      'messages are listed by the module "acme.tables" already',
    ]);
    assert.deepEqual(problemsOf({ id: "acme.sheets", messages: { title: "x" }, views: [] }), [
      "messages is not a set of strings; create it with defineMessages({ en: { … } })",
    ]);
    // Made by hand rather than by defineMessages: the catalogs alone, without the hook and the translate function.
    assert.deepEqual(problemsOf({ id: "acme.sheets", messages: { catalogs: { en: { title: "x" } }, namespace: null }, views: [] }), [
      "messages is not a set of strings; create it with defineMessages({ en: { … } })",
    ]);
  });

  test("binds nothing when the definition fails", () => {
    const messages = defineMessages({ en: { title: "Tables" } });
    problemsOf({ id: "acme.tables", messages, views: [{ id: "Bad", documentType: TABLE, load }] });
    assert.equal(boundModule(messages), null);
  });
});

describe("defineModule with slots and contributions", () => {
  test("accepts and freezes slots and contributions, and leaves them out when not given", () => {
    const definition = defineModule({
      id: "acme.tilemap",
      views: [],
      slots: [{ id: "acme.tilemap/object-types@1" }, { id: "acme.tilemap/object-types@2", cardinality: "one", internal: true }],
      contributions: [{ slot: "shell/places@1", id: "palettes", value: { title: "palettes" }, order: 2 }],
    });
    assert.equal(Object.isFrozen(definition.slots), true);
    assert.equal(Object.isFrozen(definition.slots?.[0]), true);
    assert.equal(Object.isFrozen(definition.contributions?.[0]), true);
    assert.deepEqual(definition.contributions?.[0], { slot: "shell/places@1", id: "palettes", value: { title: "palettes" }, order: 2 });
    const bare = defineModule({ id: "acme.tilemap", views: [] });
    assert.equal("slots" in bare, false);
    assert.equal("contributions" in bare, false);
  });

  test("lists every problem of the slots", () => {
    assert.deepEqual(
      problemsOf({
        id: "acme.tilemap",
        views: [],
        slots: [
          { id: "acme.npc/columns@1" },
          { id: "acme.tilemap/layers" },
          { id: "acme.tilemap/layers@1", cardinality: "two" },
          { id: "acme.tilemap/layers@1", internal: "yes" },
          "layers",
        ],
      }),
      [
        'slots[0].id "acme.npc/columns@1" belongs to "acme.npc"; a module opens slots only under its own id "acme.tilemap"',
        `slots[1].id "acme.tilemap/layers" does not match ${SLOT_ID_PATTERN.source}`,
        'slots[2].cardinality "two" is neither "many" nor "one"',
        'slots[3].id "acme.tilemap/layers@1" is declared by slots[2] already',
        "slots[3].internal is not a boolean",
        "slots[4] is not an object; create it with defineSlot(id)",
      ],
    );
    assert.deepEqual(problemsOf({ id: "acme.tilemap", views: [], slots: {} }), ["slots is not an array"]);
  });

  test("lists every problem of the contributions", () => {
    assert.deepEqual(
      problemsOf({
        id: "acme.npc",
        views: [],
        contributions: [
          { slot: "acme.tilemap/object-types@1", id: "spawn", value: 1 },
          { slot: "acme.tilemap/object-types@1", id: "spawn", value: 2 },
          { slot: "object-types", id: "Spawn", value: 3 },
          { slot: "shell/places@1", id: "cast", value: 4, order: Number.NaN },
          { slot: "shell/places@1", id: "roles" },
        ],
      }),
      [
        'contributions[1] contributes "spawn" to acme.tilemap/object-types@1 as contributions[0] does already',
        `contributions[2].slot "object-types" does not match ${SLOT_ID_PATTERN.source}`,
        'contributions[2].id "Spawn" does not match ^[a-z][a-z0-9-]{0,47}$',
        "contributions[3].order NaN is not a finite number",
        "contributions[4] has no value",
      ],
    );
    assert.deepEqual(problemsOf({ id: "acme.npc", views: [], contributions: "x" }), ["contributions is not an array"]);
  });
});
