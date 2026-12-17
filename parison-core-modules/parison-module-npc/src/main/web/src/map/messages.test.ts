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
 * Checks the words of the characters' map contributions: every language has every string with the same
 * placeholders, and every string the contributions ask for exists.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { MAP_CATALOGS, MAP_TITLES } from "./messages.ts";

/**
 * Lists the placeholders of every string of a catalog by its dotted key, plural endings folded.
 *
 * @param node - the catalog or a group of it
 * @param prefix - the key of the group
 * @returns the placeholders, joined, by key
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

test("every language has every string of the map, with the same placeholders", () => {
  const english = placeholdersOf(MAP_CATALOGS.en);
  for (const language of ["de", "ja"] as const) {
    assert.deepEqual(placeholdersOf(MAP_CATALOGS[language]), english, `${language} matches English`);
    assert.deepEqual(Object.keys(MAP_TITLES[language]).sort(), Object.keys(MAP_TITLES.en).sort(), `${language} titles`);
  }
});

test("every string the map contributions ask for exists in English", () => {
  const english = placeholdersOf(MAP_CATALOGS.en);
  const directory = import.meta.dirname;
  const files = readdirSync(directory, { recursive: true, encoding: "utf8" }).filter((name) => /\.tsx?$/u.test(name) && !name.includes(".test."));
  let asked = 0;
  for (const file of files) {
    const source = readFileSync(join(directory, file), "utf8");
    for (const match of source.matchAll(/\bt\("([\w.]+)"/gu)) {
      asked++;
      assert.ok(english.has(match[1] ?? ""), `${file} asks for ${match[1] ?? ""}`);
    }
  }
  assert.ok(asked > 10, "the check found the strings");
});
