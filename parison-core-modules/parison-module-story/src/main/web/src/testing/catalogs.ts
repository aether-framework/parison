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
 * The check every catalog of strings has to pass, shared by the tests of the module's screens.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";

/** The languages of the UI. */
const LANGUAGES = ["en", "de", "ja"] as const;

/** A level of a catalog: strings and further levels. */
interface Level {
  /** A string or a further level by its key. */
  readonly [key: string]: string | Level;
}

/**
 * Collects the strings of a catalog by key, levels joined with dots and a plural family under its base key.
 *
 * @param level - the catalog or a level of it
 * @param prefix - the keys above
 * @returns the strings, those of a plural family joined
 */
function stringsOf(level: Level, prefix = ""): Map<string, string> {
  const found = new Map<string, string>();
  for (const [key, value] of Object.entries(level)) {
    const path = `${prefix}${key.replace(/_(zero|one|two|few|many|other)$/u, "")}`;
    if (typeof value === "string") found.set(path, `${found.get(path) ?? ""} ${value}`);
    else for (const [inner, text] of stringsOf(value, `${path}.`)) found.set(inner, text);
  }
  return found;
}

/**
 * Checks that a catalog says everything in every language, with the same placeholders, written with double braces.
 *
 * @param catalogs - the catalog per language
 * @throws AssertionError if a string is missing, empty or fills other placeholders than the English one
 */
export function assertCatalogs(catalogs: Readonly<Record<(typeof LANGUAGES)[number], Level>>): void {
  const placeholders = (text: string | undefined): string => [...new Set([...(text ?? "").matchAll(/\{\{(\w+)\}\}/gu)].map((match) => match[1]))].sort().join(",");
  const english = stringsOf(catalogs.en);
  for (const language of LANGUAGES) {
    const strings = stringsOf(catalogs[language]);
    assert.deepEqual([...strings.keys()].sort(), [...english.keys()].sort(), `${language} has the English keys`);
    for (const [key, text] of strings) {
      assert.notEqual(text.trim(), "", `${language}: ${key} says something`);
      assert.equal(placeholders(text), placeholders(english.get(key)), `${language}: ${key} fills the English placeholders`);
      assert.doesNotMatch(text, /(?<!\{)\{\w+\}(?!\})/u, `${language}: ${key} uses {{name}} placeholders`);
    }
  }
}
