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
 * Tests that every word the module's contributions and veils name exists in English, German and Japanese.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { CATALOGS } from "./messages.ts";
import { SEASONS, TIMES, WEATHERS } from "./shader.ts";

/**
 * Looks a dotted key up in a catalog.
 *
 * @param catalog - the catalog
 * @param key - the key, such as `preview.night`
 * @returns the text, or `undefined`
 */
function lookUp(catalog: unknown, key: string): unknown {
  return key.split(".").reduce<unknown>((node, part) => (typeof node === "object" && node !== null ? (node as Record<string, unknown>)[part] : undefined), catalog);
}

test("every title, choice and veil has its words in every language", () => {
  const keys = [
    "preview.overlay",
    "preview.time",
    "preview.weather",
    "preview.season",
    "preview.none",
    "dataFile.title",
    "dataFile.body",
    ...[...TIMES, ...WEATHERS, ...SEASONS].map((value) => `preview.${value}`),
    ...["grading", "clouds", "dusk", "night"].map((effect) => `preview.effect.${effect}`),
  ];
  for (const language of ["en", "de", "ja"] as const) {
    for (const key of keys) {
      assert.equal(typeof lookUp(CATALOGS[language], key), "string", `${language}: ${key}`);
    }
  }
});

/**
 * Lists every string of a catalog by its dotted key.
 *
 * @param node - the catalog or a part of it
 * @param prefix - the key so far
 * @returns the strings by key
 */
function leaves(node: unknown, prefix = ""): Map<string, string> {
  const out = new Map<string, string>();
  if (typeof node === "string") {
    out.set(prefix, node);
  } else if (typeof node === "object" && node !== null) {
    for (const [key, value] of Object.entries(node)) {
      for (const [inner, text] of leaves(value, prefix === "" ? key : `${prefix}.${key}`)) {
        out.set(inner, text);
      }
    }
  }
  return out;
}

/**
 * Returns the placeholders of a string, sorted.
 *
 * @param text - the string
 * @returns its placeholder names
 */
function placeholders(text: string): string[] {
  return [...text.matchAll(/\{\{(\w+)\}\}/g)].map((match) => match[1] as string).sort();
}

test("every language has the same keys and placeholders as English", () => {
  const english = leaves(CATALOGS.en);
  for (const language of ["de", "ja"] as const) {
    const other = leaves(CATALOGS[language]);
    assert.deepEqual([...other.keys()].sort(), [...english.keys()].sort(), language);
    for (const [key, text] of english) {
      assert.deepEqual(placeholders(other.get(key) ?? ""), placeholders(text), `${language}: ${key}`);
    }
  }
});

test("the German strings address the person with du, never Sie", () => {
  for (const [key, text] of leaves(CATALOGS.de)) {
    assert.doesNotMatch(text, /\b(Sie|Ihr|Ihre|Ihnen)\b/, key);
  }
});
