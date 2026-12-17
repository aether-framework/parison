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
 * Checks that the cast editors' and the basics' words exist in every language with the same placeholders.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { BASICS_CATALOGS } from "../../editor/basics/messages.ts";
import { CAST_EDITOR_CATALOGS } from "./messages.ts";

/**
 * Lists the keys of a catalog as dotted paths, with plural suffixes dropped.
 *
 * @param node - the catalog or a part of it
 * @param prefix - the path so far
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
 * Lists the placeholders of every string of a catalog; of plural forms, the last form's.
 *
 * @param node - the catalog or a part of it
 * @param prefix - the path so far
 * @returns the sorted placeholder names by path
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

for (const [name, catalogs] of [
  ["cast editors", CAST_EDITOR_CATALOGS],
  ["basics", BASICS_CATALOGS],
] as const) {
  test(`the ${name} have every string in every language, with the same placeholders`, () => {
    const english = keysOf(catalogs.en);
    const englishPlaceholders = placeholdersOf(catalogs.en);
    for (const language of ["de", "ja"] as const) {
      assert.deepEqual([...keysOf(catalogs[language])].sort(), [...english].sort(), `${language} has the English keys`);
      for (const [key, names] of placeholdersOf(catalogs[language])) {
        assert.equal(names, englishPlaceholders.get(key), `${language}: ${key} fills the English placeholders`);
      }
    }
  });

  test(`the ${name} write no placeholder with single braces and leave no string empty`, () => {
    for (const language of ["en", "de", "ja"] as const) {
      const text = JSON.stringify(catalogs[language]);
      assert.doesNotMatch(text, /(?<!\{)\{\w+\}(?!\})/u, `${language} uses {{name}} placeholders`);
      assert.doesNotMatch(text, /:""/u, `${language} has no empty string`);
    }
  });
}
