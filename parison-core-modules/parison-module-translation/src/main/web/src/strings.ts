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
 * What the service `core.translation/strings@1` answers: a string of a table as other modules see it, with its source
 * text and the state of each language. Loaded when another module first asks, so the bundle's entry stays small.
 *
 * @packageDocumentation
 */

import type { ServiceDocument } from "@parison/module-sdk";

import type { StringInfo } from "./api.ts";
import { rowsOf } from "./owned/rows.ts";
import { textState } from "./states.ts";
import { textOf, type TranslationEntry, type TranslationTable } from "./table.ts";

/**
 * Returns every string with a key, in the given tables.
 *
 * @param tables - the tables the person may see, ordered by name and then id
 * @param key - the key
 * @returns the strings, in the order of the tables
 */
export function findStrings(tables: readonly ServiceDocument<TranslationTable>[], key: string): readonly StringInfo[] {
  const found: StringInfo[] = [];
  for (const table of tables) {
    const entry = table.content.entries.find((candidate) => candidate.key === key);
    if (entry !== undefined) {
      found.push(stringInfo(table, entry));
    }
  }
  return Object.freeze(found);
}

/**
 * Returns one string by the ids of its table and entry.
 *
 * @param tables - the tables the person may see
 * @param tableId - the table's id
 * @param entryId - the entry's id
 * @returns the string, or `null` when the table is not among the given ones or has no such entry
 */
export function stringOf(tables: readonly ServiceDocument<TranslationTable>[], tableId: string, entryId: string): StringInfo | null {
  const table = tables.find((candidate) => candidate.id === tableId);
  const entry = table?.content.entries.find((candidate) => candidate.id === entryId);
  return table === undefined || entry === undefined ? null : stringInfo(table, entry);
}

/**
 * Returns the strings that are the texts of a document, such as the lines of a scene.
 *
 * @param tables - the tables the person may see, ordered by name and then id
 * @param document - the document's id
 * @returns the strings by slot, frozen; empty when the document has no text the person may see
 */
export function stringsOfDocument(tables: readonly ServiceDocument<TranslationTable>[], document: string): Readonly<Record<string, StringInfo>> {
  const byContent = new Map(tables.map((table) => [table.content, table]));
  const found: Record<string, StringInfo> = {};
  for (const [slot, { table, entry }] of rowsOf([...byContent.keys()], document)) {
    const holder = byContent.get(table);
    if (holder !== undefined) {
      found[slot] = stringInfo(holder, entry);
    }
  }
  return Object.freeze(found);
}

/**
 * Describes one entry for another module.
 *
 * @param table - the table
 * @param entry - one of its entries
 * @returns the frozen description, with the state of every language but the source language, in the table's order
 */
function stringInfo(table: ServiceDocument<TranslationTable>, entry: TranslationEntry): StringInfo {
  const content = table.content;
  const status: Record<string, StringInfo["status"][string]> = {};
  for (const locale of content.locales) {
    if (locale !== content.sourceLocale) {
      status[locale] = textState(content, entry, locale);
    }
  }
  const source = textOf(entry, content.sourceLocale);
  return Object.freeze({
    table: table.id,
    tableName: table.name,
    entry: entry.id,
    key: entry.key,
    sourceLocale: content.sourceLocale,
    source: source === undefined || source === "" ? null : source,
    status: Object.freeze(status),
  });
}
