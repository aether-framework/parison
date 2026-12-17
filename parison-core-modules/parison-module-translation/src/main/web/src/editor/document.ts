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
 * The document type of translation tables, with the rules and place names in the reader's language.
 *
 * @remarks
 * Kept free of React and the UI kit, so the module's entry and its Node tests can load it.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ContentContext, ContentProblem, DocumentTypeRef, JsonPath } from "@parison/module-sdk";

import { messages } from "../messages.ts";
import { MAX_KEY_LENGTH, parseTable, validateTable } from "../table.ts";
import type { TableProblem, TranslationTable } from "../table.ts";
import { tableScopes } from "./access/scopes.ts";

/**
 * The id of the module, the same as the Java side declares.
 */
export const MODULE_ID = "core.translation";

/** The names {@link displayLanguage} found, by interface language and tag; a handful per session. */
const languageNames = new Map<string, string>();

/**
 * Names a language in another language, falling back to its tag.
 *
 * @remarks
 * Uses `Intl.DisplayNames`; a tag the runtime cannot name, or a malformed one, is returned as it is.
 *
 * @example
 * ```ts
 * displayLanguage("de", "en");    // "German"
 * displayLanguage("ja", "de");    // "Japanisch"
 * displayLanguage("x-none", "en"); // "x-none"
 * ```
 *
 * @param tag - the language tag to name
 * @param uiLanguage - the language to name it in
 * @returns the name, or `tag` when it has none
 */
export function displayLanguage(tag: string, uiLanguage: string): string {
  const cacheKey = `${uiLanguage} ${tag}`;
  let name = languageNames.get(cacheKey);
  if (name === undefined) {
    try {
      name = new Intl.DisplayNames([uiLanguage], { type: "language", fallback: "code" }).of(tag) ?? tag;
    } catch {
      name = tag;
    }
    languageNames.set(cacheKey, name);
  }
  return name;
}

/**
 * Describes a broken rule of a table in a language.
 *
 * @param problem - the problem
 * @param language - the interface language
 * @returns the description
 */
export function problemMessage(problem: TableProblem, language: string): string {
  return messages.translate(`problem.${problem.rule}`, { value: problem.value, max: MAX_KEY_LENGTH }, language);
}

/**
 * Checks a table against the rules, with messages in the reader's language; `DocumentOptions.validate`.
 *
 * @param table - the table
 * @param context - the moment of the check, with the interface language
 * @returns the problems, empty when the table is valid
 */
export function validateTableIn(table: TranslationTable, context: ContentContext): readonly ContentProblem[] {
  return validateTable(table, (problem) => problemMessage(problem, context.language));
}

/**
 * Names a place in a table for the notices about other people's changes; `DocumentOptions.describe`.
 *
 * @remarks
 * A text is named by its key and language, such as `menu.start · German`; a note, a key and a whole entry by the key.
 * An entry the content no longer has is named by its id.
 *
 * @example
 * ```ts
 * describePlace(["entries", { id }, "texts", "de"], table, { language: "en" }); // "menu.start · German"
 * ```
 *
 * @param path - the place
 * @param table - the content the place is in
 * @param context - the moment, with the interface language
 * @returns the name of the place
 */
export function describePlace(path: JsonPath, table: TranslationTable, context: ContentContext): string {
  const language = context.language;
  const [first, second, third, fourth] = path;
  if (first === "sourceLocale") {
    return messages.translate("place.source", {}, language);
  }
  if (first === "locales") {
    return messages.translate("place.languages", {}, language);
  }
  if (first !== "entries" || second === undefined) {
    return messages.translate("place.table", {}, language);
  }
  const entry =
    typeof second === "object" ? table.entries.find((each) => each.id === second.id)
      : typeof second === "number" ? table.entries[second] : undefined;
  const key = entry?.key ?? (typeof second === "object" ? second.id : String(second));
  if (third === "texts" && typeof fourth === "string") {
    return messages.translate("place.text", { key, language: displayLanguage(fourth, language) }, language);
  }
  if (third === "note") {
    return messages.translate("place.note", { key }, language);
  }
  if (third === "key") {
    return messages.translate("place.key", { key }, language);
  }
  return messages.translate("place.entry", { key }, language);
}

/**
 * The document type of translation tables, as the server registers it.
 *
 * @remarks
 * Content is read with {@link parseTable}, checked with {@link validateTableIn} and its places named with
 * {@link describePlace}, both in the reader's interface language. {@link tableScopes} names the languages a change
 * touches, so a language the person may not change shows read-only before the server would refuse it.
 */
export const TABLE: DocumentTypeRef<TranslationTable> = documentType<TranslationTable>(MODULE_ID, "table", {
  parse: parseTable,
  validate: validateTableIn,
  describe: describePlace,
  scopes: tableScopes,
});
