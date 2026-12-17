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
 * Tests that the module's strings exist in English, German and Japanese.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { CATALOGS } from "./messages.ts";

test("the module's title and description have their words in every language", () => {
  for (const language of ["en", "de", "ja"] as const) {
    assert.equal(typeof CATALOGS[language].module.title, "string", `${language}: module.title`);
    assert.notEqual(CATALOGS[language].module.title, "", `${language}: module.title`);
    assert.equal(typeof CATALOGS[language].module.description, "string", `${language}: module.description`);
    assert.notEqual(CATALOGS[language].module.description, "", `${language}: module.description`);
  }
});

/**
 * Lists the keys of a catalog, levels joined with dots, with a plural family as its base key.
 *
 * @param node - the catalog or a level of it
 * @param prefix - the keys above
 * @returns the keys
 */
function keysOf(node: object, prefix = ""): Set<string> {
  const keys = new Set<string>();
  for (const [key, value] of Object.entries(node)) {
    const path = `${prefix}${key.replace(/_(zero|one|two|few|many|other)$/u, "")}`;
    if (typeof value === "object" && value !== null) for (const inner of keysOf(value as object, `${path}.`)) keys.add(inner);
    else keys.add(path);
  }
  return keys;
}

/**
 * Lists the placeholders of every string of a catalog by key.
 *
 * @param node - the catalog or a level of it
 * @param prefix - the keys above
 * @returns the placeholders by key, sorted
 */
function placeholdersOf(node: object, prefix = ""): Map<string, string> {
  const found = new Map<string, string>();
  for (const [key, value] of Object.entries(node)) {
    const path = `${prefix}${key.replace(/_(zero|one|two|few|many|other)$/u, "")}`;
    if (typeof value === "object" && value !== null) for (const [inner, names] of placeholdersOf(value as object, `${path}.`)) found.set(inner, names);
    else found.set(path, [...new Set([...String(value).matchAll(/\{\{(\w+)\}\}/gu)].map((match) => match[1]))].sort().join(","));
  }
  return found;
}

test("every language has every string, with the same placeholders", () => {
  const english = keysOf(CATALOGS.en);
  const englishPlaceholders = placeholdersOf(CATALOGS.en);
  for (const language of ["de", "ja"] as const) {
    assert.deepEqual([...keysOf(CATALOGS[language])].sort(), [...english].sort(), `${language} has the English keys`);
    for (const [key, names] of placeholdersOf(CATALOGS[language])) {
      assert.equal(names, englishPlaceholders.get(key), `${language}: ${key} fills the English placeholders`);
    }
  }
});

test("no string is written with single braces", () => {
  for (const language of ["en", "de", "ja"] as const) {
    assert.doesNotMatch(JSON.stringify(CATALOGS[language]), /(?<!\{)\{\w+\}(?!\})/u, `${language} uses {{name}} placeholders`);
  }
});
