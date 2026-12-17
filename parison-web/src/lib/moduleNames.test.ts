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
 * Tests of the names people read for documents: the one the server named is shown in their language, every other name
 * stays as it is stored.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { ModuleInfo } from "../api/types.ts";
import { documentTitle, rememberModuleNames } from "./moduleNames.ts";

/**
 * Modules with a type held once, one of two words, one without a title, one a project may hold many of and one whose
 * documents other modules make and name after themselves.
 */
const MODULES = [
  {
    id: "acme.world",
    documents: [
      { name: "world", onePerProject: true, displayName: { text: "World settings", translations: { de: "Welt", ja: "世界" } } },
      { name: "cast_list", onePerProject: true, displayName: { text: "Cast", translations: { de: "Besetzung" } } },
      { name: "plain", onePerProject: true },
      { name: "map", displayName: { text: "Map", translations: { de: "Karte" } } },
      { name: "texts", namedAfterModules: true, displayName: { text: "Texts", translations: { de: "Texte" } } },
    ],
  },
  { id: "acme.people", displayName: "People", displayNames: { de: "Leute", ja: "人々" }, documents: [] },
] as unknown as readonly ModuleInfo[];

/**
 * Names a document of the test module.
 *
 * @param type - its type
 * @param name - its stored name
 * @param language - the interface language
 * @returns the name shown
 */
function shown(type: string, name: string, language: string): string {
  return documentTitle({ module: "acme.world", type, name }, MODULES, language);
}

describe("documentTitle", () => {
  it("puts the name the server gave into the person's language", () => {
    assert.equal(shown("world", "World", "de"), "Welt");
    assert.equal(shown("world", "World", "ja"), "世界");
    assert.equal(shown("world", "World", "en"), "World settings");
    assert.equal(shown("cast_list", "Cast list", "de"), "Besetzung");
  });

  it("keeps every name a person gave", () => {
    for (const name of ["Eldoria", "World 2", "world", "Welt", ""]) {
      assert.equal(shown("world", name, "de"), name);
    }
  });

  it("keeps the names of types a project may hold many of, and of types without a title", () => {
    assert.equal(shown("map", "Map", "de"), "Map");
    assert.equal(shown("plain", "Plain", "de"), "Plain");
  });

  it("puts the name of the module that made a document into the person's language", () => {
    assert.equal(shown("texts", "People", "de"), "Leute");
    assert.equal(shown("texts", "People", "ja"), "人々");
    assert.equal(shown("texts", "People", "en"), "People");
  });

  it("keeps a module's name where modules make no documents, and every other name of such a type", () => {
    assert.equal(shown("map", "People", "de"), "People");
    for (const name of ["Leute", "People 2", "people", "Texts", ""]) {
      assert.equal(shown("texts", name, "de"), name);
    }
  });

  it("knows the name of a maker that is no longer installed", () => {
    rememberModuleNames([{ id: "acme.gone", displayName: "Beasts", displayNames: { de: "Bestien" } }]);
    assert.equal(shown("texts", "Beasts", "de"), "Bestien");
    rememberModuleNames([]);
    assert.equal(shown("texts", "Beasts", "de"), "Beasts");
  });

  it("keeps the stored name while the modules are unknown or the type is gone", () => {
    const world = { module: "acme.world", type: "world", name: "World" };
    assert.equal(documentTitle(world, undefined, "de"), "World");
    assert.equal(documentTitle(world, [], "de"), "World");
    assert.equal(shown("gone", "Gone", "de"), "Gone");
  });
});
