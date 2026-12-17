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
 * Lists the keys of a catalog, levels joined with dots and plural suffixes dropped.
 *
 * @param catalog - the catalog
 * @param prefix - the keys of the levels above
 * @returns the keys
 */
function keysOf(catalog: object, prefix = ""): string[] {
  return Object.entries(catalog).flatMap(([key, value]) =>
    typeof value === "string" ? [`${prefix}${key.replace(/_(zero|one|two|few|many|other)$/, "")}`] : keysOf(value as object, `${prefix}${key}.`),
  );
}

test("every string has its words in every language", () => {
  const english = new Set(keysOf(CATALOGS.en));
  for (const language of ["de", "ja"] as const) {
    assert.deepEqual(new Set(keysOf(CATALOGS[language])), english, language);
  }
});

test("no language leaves a text empty", () => {
  for (const language of ["en", "de", "ja"] as const) {
    const empty = keysOf(CATALOGS[language]).filter((key) => {
      const value = key.split(".").reduce<unknown>((at, part) => (at as Record<string, unknown>)?.[part], CATALOGS[language]);
      return value === "";
    });
    assert.deepEqual(empty, [], language);
  }
});
